"""Run as withfamlive. Real PostGIS and HTTP, synthetic identities in this process only."""
import time
import unittest
from unittest.mock import patch
from uuid import uuid4
from aiohttp.test_utils import TestClient, TestServer
import live


class Gateway(unittest.IsolatedAsyncioTestCase):
    async def test_stream(self):
        owner, viewer, grant = [str(uuid4()) for _ in range(3)]
        async with TestClient(TestServer(live.app)) as c:
            url = '/wf-live/watch?owner=' + owner + '&id=' + grant
            self.assertEqual((await c.get(url)).status, 401)
            self.assertEqual((await c.post('/wf-live/point')).status, 401)
            allowed = True

            async def identity(req):
                return (owner if req.method == 'POST' else viewer), time.time()+60

            async def authorize(req, a, b, g):
                if not allowed or (a,b,str(g)) != (owner,viewer,grant):
                    raise live.web.HTTPForbidden()
                return 0

            with patch.object(live, 'identity', identity), patch.object(live, 'authorize', authorize):
                try:
                    self.assertEqual((await c.get(url[:-36]+str(uuid4()))).status, 403)
                    ws = await c.ws_connect(url)
                    fix = dict(viewer=viewer, id=grant, lat=12.5, lon=77.5, accuracy=10,
                               fixed=int(time.time()*1000), speed=3, travel='RIDE')
                    async def post(**changes):
                        async with c.post('/wf-live/point', json={**fix, **changes}) as response:
                            if response.status == 204:
                                self.assertEqual(response.headers['X-Live-Viewer'], '1' if not ws.closed else '0')
                            return response.status
                    self.assertEqual(await post(lat=91), 400)
                    self.assertEqual(await post(fixed=1), 400)
                    self.assertEqual(await post(), 204)
                    self.assertEqual((await ws.receive_json(timeout=5))['lat'], 12.5)
                    self.assertEqual(await post(fixed=fix['fixed']-1), 409)
                    await ws.close()
                    ws = await c.ws_connect(url)
                    self.assertEqual((await ws.receive_json(timeout=5))['fixed'], fix['fixed'])
                    await ws.close()
                    self.assertEqual(await post(fixed=fix['fixed']+1), 204)
                    allowed = False
                    self.assertEqual(await post(), 403)
                    self.assertEqual((await c.get(url)).status, 403)
                finally:
                    await live.app['db'].execute('DELETE FROM live_pin WHERE owner_id=$1',owner)


if __name__ == '__main__':
    unittest.main()
