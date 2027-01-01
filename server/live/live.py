"""Single worker test gateway. Firebase rules authorize each pair."""
import asyncio
import re
import time
from datetime import datetime
from uuid import UUID

import asyncpg
import requests
from aiohttp import ClientSession, ClientTimeout, web
from cachecontrol import CacheControl
from google.auth.transport.requests import Request
from google.oauth2.id_token import verify_firebase_token

PROJECT = 'withfam-ec54d'
BASE = f'https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents'
certs = Request(session=CacheControl(requests.Session()))
watchers = {}
sockets = set()


async def close_sockets(app):
    await asyncio.gather(*(ws.close(code=1001) for ws in list(sockets)), return_exceptions=True)



fields = 'ST_Y(position::geometry) lat,ST_X(position::geometry) lon,fixed,accuracy,speed,heading,travel'
upsert = """INSERT INTO live_pin AS p VALUES($1,$2,$3,ST_SetSRID(ST_Point($4,$5),4326)::geography,$6,$7,$8,$9,$10)
 ON CONFLICT(owner_id,viewer_id) DO UPDATE SET
 (grant_id,position,fixed,accuracy,speed,heading,travel) =
 (excluded.grant_id,excluded.position,excluded.fixed,excluded.accuracy,excluded.speed,excluded.heading,excluded.travel)
 WHERE excluded.fixed > p.fixed OR excluded.grant_id <> p.grant_id RETURNING """ + fields


def uid(value):
    if not isinstance(value, str) or not re.fullmatch('[A-Za-z0-9_-]{1,128}', value):
        raise web.HTTPBadRequest()
    return value


async def identity(request):
    auth = request.headers.get('Authorization', '')
    if not auth.startswith('Bearer '):
        raise web.HTTPUnauthorized()
    try:
        claims = await asyncio.to_thread(verify_firebase_token, auth[7:], certs, audience=PROJECT)
    except Exception:
        raise web.HTTPUnauthorized() from None
    if claims['iss'] != 'https://securetoken.google.com/' + PROJECT or claims.get('email_verified') is not True:
        raise web.HTTPForbidden()
    return uid(claims['sub']), claims['exp']


async def document(request, path, mask=None):
    async with request.app['http'].get(BASE + path,
            params={'mask.fieldPaths': mask} if mask else None, headers={
            'Authorization': request.headers['Authorization']}, allow_redirects=False) as resp:
        if resp.status != 200:
            raise web.HTTPForbidden()
        return (await resp.json()).get('fields', {})


def stamp(field):
    return datetime.fromisoformat(field['timestampValue'].replace('Z', '+00:00')).timestamp()


async def authorize(request, owner, viewer, grant):
    if owner == viewer:
        raise web.HTTPForbidden()
    g = await document(request, f'/wfUsers/{owner}/shares/{viewer}')
    if g['id']['stringValue'] != str(grant) or (
            'nullValue' not in g['until'] and stamp(g['until']) <= time.time()):
        raise web.HTTPForbidden()
    profile = await document(request, f'/wfUsers/{request["me"]}', 'circle')
    cid = uid(profile['circle']['stringValue'])
    member = await document(request, f'/wfCircles/{cid}/members/{owner}', 'bubbleUntil')
    if 'bubbleUntil' in member and stamp(member['bubbleUntil']) > time.time():
        raise web.HTTPForbidden()
    return stamp(g['from']) * 1000


def validate(d):
    speed, heading, mode = d.get('speed'), d.get('heading'), d.get('travel')
    if not (type(d['fixed']) is int and -10 <= time.time()-d['fixed']/1000 <= 120
            and -90 <= d['lat'] <= 90 and -180 <= d['lon'] <= 180 and 0 < d['accuracy'] <= 75
            and (speed is None or 0 <= speed <= 75)
            and (heading is None or (speed >= 1 and 0 <= heading < 360))
            and (mode is None or (speed is not None and mode in
                 'STILL WALK RUN CYCLE RIDE CAR MOTO BUS RAIL AUTO MOVING'.split()))):
        raise web.HTTPBadRequest()


async def publish(request):
    owner, _ = await identity(request)
    request['me'] = owner
    try:
        d = await request.json()
        viewer, grant = uid(d['viewer']), UUID(d['id'])
        validate(d)
    except (KeyError, TypeError, ValueError, AttributeError, OverflowError):
        raise web.HTTPBadRequest()
    key = owner, viewer, grant
    if d['fixed'] < await authorize(request, *key):
        raise web.HTTPForbidden()
    row = await request.app['db'].fetchrow(upsert, *key, d['lon'], d['lat'], d['fixed'],
                                           d['accuracy'], d.get('speed'), d.get('heading'), d.get('travel'))
    if row:
        for signal in watchers.get(key, ()):
            signal.set()
    return web.Response(status=204 if row else 409,
                        headers={'X-Live-Viewer': '1' if watchers.get(key) else '0'})


async def watch(request):
    viewer, expiry = await identity(request)
    request['me'] = viewer
    try:
        key = uid(request.query['owner']), viewer, UUID(request.query['id'])
    except (KeyError, ValueError):
        raise web.HTTPBadRequest()
    await authorize(request, *key)
    ws = web.WebSocketResponse(heartbeat=30, max_msg_size=256)
    await ws.prepare(request)
    sockets.add(ws)
    signal = asyncio.Event()
    watchers.setdefault(key, set()).add(signal)
    signal.set()

    async def receive():
        async for _ in ws:
            break

    reader = asyncio.create_task(receive())
    last = 0
    try:
        while time.time() < expiry and not reader.done():
            waiting = asyncio.create_task(signal.wait())
            try:
                await asyncio.wait([waiting, reader], timeout=30, return_when=asyncio.FIRST_COMPLETED)
            finally:
                waiting.cancel()
            if not signal.is_set() or reader.done():
                continue
            signal.clear()
            row = await request.app['db'].fetchrow('SELECT ' + fields +
                ' FROM live_pin WHERE owner_id=$1 AND viewer_id=$2 AND grant_id=$3', *key)
            if row and row['fixed'] > last and row['fixed'] > (time.time()-900)*1000:
                start = await authorize(request, *key)
                if time.time() >= expiry or row['fixed'] < start:
                    break
                await ws.send_json(dict(row))
                last = row['fixed']
    except (web.HTTPException, ConnectionError, asyncio.TimeoutError):
        pass
    finally:
        sockets.discard(ws)
        watchers[key].remove(signal)
        if not watchers[key]:
            del watchers[key]
        reader.cancel()
        await ws.close()
    return ws


async def purge(db):
    while True:
        try:
            await db.execute('DELETE FROM live_pin WHERE fixed < $1', int((time.time()-900)*1000))
        except (asyncpg.PostgresError, OSError, asyncio.TimeoutError):
            print('Location cleanup failed, retrying in one minute', flush=True)
        await asyncio.sleep(60)


async def resources(app):
    async with asyncpg.create_pool(database='withfam_live', host='/var/run/postgresql',
                                   min_size=1, max_size=4) as db, ClientSession(timeout=ClientTimeout(total=5)) as http:
        app['db'], app['http'] = db, http
        task = asyncio.create_task(purge(db))
        yield
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)


async def health(request):
    await request.app['db'].fetchval('SELECT postgis_version()')
    return web.json_response({'ok': True})


app = web.Application()
app.cleanup_ctx.append(resources)
app.on_shutdown.append(close_sockets)
app.add_routes([web.get('/wf-live/health', health), web.post('/wf-live/point', publish),
                web.get('/wf-live/watch', watch)])
if __name__ == '__main__':
    web.run_app(app, host='127.0.0.1', port=8094, access_log=None, shutdown_timeout=4)
