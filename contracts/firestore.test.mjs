import {initializeTestEnvironment,assertFails,assertSucceeds} from '@firebase/rules-unit-testing'
import {doc,setDoc,updateDoc,deleteField,Bytes,getDoc,writeBatch,serverTimestamp,Timestamp,deleteDoc,getDocs,collection} from 'firebase/firestore'
import {strictEqual} from 'node:assert'
import {readFileSync} from 'node:fs'
const env = await initializeTestEnvironment({projectId:'demo-withfam',firestore:{host:'127.0.0.1',port:8181,rules:readFileSync('firestore.rules','utf8')}})
try {
await env.clearFirestore()
const user=(id,verified=true)=>env.authenticatedContext(id,{email_verified:verified}).firestore()
const a=user('a'),b=user('b'),c=user('c')
const enroll=(db,id,code='')=>{
 const w=writeBatch(db)
 if(code) w.update(doc(db,'wfInvites/'+code),{used:id})
 else w.set(doc(db,'wfCircles/home'),{owner:id,name:'Family'})
 w.set(doc(db,'wfUsers/'+id),{circle:'home',code})
 w.set(doc(db,'wfCircles/home/members/'+id),{name:id})
 return w.commit()
}
await assertFails(getDoc(doc(user('a',false),'wfUsers/a')))
await assertSucceeds(getDoc(doc(a,'wfUsers/a')))
await assertSucceeds(enroll(a,'a'))
await assertSucceeds(setDoc(doc(a,'wfInvites/code'),{used:'',circle:'home',created:serverTimestamp()}))
await assertSucceeds(getDoc(doc(b,'wfInvites/code')))
await assertSucceeds(enroll(b,'b','code'))
await assertFails(enroll(c,'c','code'))
await assertSucceeds(getDocs(collection(b,'wfCircles/home/members')))
await assertFails(getDocs(collection(c,'wfCircles/home/members')))
const path='wfUsers/a/shares/b', pin=path+'/points/latest'
const grant={id:'g1',from:serverTimestamp(),ongoing:true,until:null}
await assertSucceeds(getDoc(doc(b,path)))
await assertFails(setDoc(doc(b,path),grant))
await assertSucceeds(setDoc(doc(a,path),grant))
const point=()=>({lat:12,lon:77,accuracy:20,received:serverTimestamp(),time:Timestamp.now(),id:'g1'})
await assertSucceeds(getDoc(doc(b,pin)))
const member='wfCircles/home/members/a'
await assertSucceeds(updateDoc(doc(a,member),{photo:Bytes.fromUint8Array(new Uint8Array(256))}))
await assertFails(updateDoc(doc(b,member),{photo:deleteField()}))
await assertFails(updateDoc(doc(a,member),{photo:Bytes.fromUint8Array(new Uint8Array(32769))}))
const placeA='wfCircles/home/places/home-place'
const longLabel='Vijaya Vittala Institute of Technology'
const placeDoc={label:longLabel,lat:12.9716,lon:77.5946,radius:100,createdBy:'a',createdByName:'Alice',created:serverTimestamp()}
await assertFails(setDoc(doc(c,placeA),placeDoc))
await assertFails(setDoc(doc(b,placeA),placeDoc))
await assertFails(setDoc(doc(a,placeA),{...placeDoc,label:''}))
await assertSucceeds(setDoc(doc(a,placeA),placeDoc))
strictEqual((await getDoc(doc(b,placeA))).data().label,longLabel)
const extendedLabel=longLabel.repeat(4)
await assertSucceeds(updateDoc(doc(a,placeA),{label:extendedLabel}))
strictEqual((await getDoc(doc(b,placeA))).data().label,extendedLabel)
await assertFails(updateDoc(doc(a,placeA),{label:'   '}))
await assertSucceeds(getDocs(collection(b,'wfCircles/home/places')))
await assertFails(getDocs(collection(c,'wfCircles/home/places')))
await assertFails(updateDoc(doc(b,placeA),{label:'Hijacked'}))
await assertSucceeds(updateDoc(doc(a,placeA),{label:'Our Home',radius:120}))
await assertFails(deleteDoc(doc(b,placeA)))
await assertSucceeds(deleteDoc(doc(a,placeA)))
const devA='wfUsers/a/devices/phone1'
await assertFails(setDoc(doc(b,devA),{token:'t'.repeat(30),platform:'android',updated:serverTimestamp()}))
await assertSucceeds(setDoc(doc(a,devA),{token:'t'.repeat(30),platform:'android',updated:serverTimestamp()}))
await assertFails(getDoc(doc(b,devA)))
const evtA='wfCircles/home/events/evt1'
const evtDoc={eventId:'evt1',circle:'home',subject:'a',subjectName:'Alice',type:'ARRIVED',placeId:'p1',placeLabel:'Home',observedAt:Timestamp.now(),created:serverTimestamp(),dispatched:false}
await assertFails(setDoc(doc(c,evtA),evtDoc))
await assertFails(setDoc(doc(b,evtA),evtDoc))
await assertFails(setDoc(doc(a,evtA),{...evtDoc,lat:12.97,lon:77.59}))
await assertSucceeds(setDoc(doc(a,evtA),evtDoc))
const ride={...evtDoc,eventId:'ride1',placeLabel:'',placeId:'',type:'RIDE_CHECK'}
const ridePath='wfCircles/home/events/ride1'
await assertFails(setDoc(doc(b,ridePath),ride))
await assertFails(setDoc(doc(c,ridePath),ride))
await assertFails(setDoc(doc(a,ridePath),{...ride,placeLabel:'Home'}))
await assertFails(setDoc(doc(a,ridePath),{...ride,observedAt:Timestamp.fromMillis(Date.now()-600000)}))
await assertSucceeds(setDoc(doc(a,ridePath),ride))
await assertFails(setDoc(doc(a,ridePath),ride))
await assertSucceeds(setDoc(doc(a,'wfCircles/home/events/reply1'),{...ride,type:'RIDE_REPLY',eventId:'reply1'}))
await assertSucceeds(getDocs(collection(b,'wfCircles/home/events')))
await assertFails(updateDoc(doc(a,evtA),{dispatched:true}))
await assertFails(deleteDoc(doc(a,evtA)))
await assertFails(setDoc(doc(a,pin),{...point(),battery:81}))
await assertFails(updateDoc(doc(b,path),{shareBattery:true}))
await assertSucceeds(updateDoc(doc(a,path),{shareBattery:true}))
const power=path+'/power/latest',alert=path+'/events/battery'
const state={id:'g1',percent:18,charging:false,updated:serverTimestamp()}
const sendPower=(type)=>{
 const batch=writeBatch(a)
 batch.set(doc(a,power),state)
 batch.set(doc(a,alert),{type,id:'g1',eventId:'a'.repeat(36),created:serverTimestamp(),dispatched:false})
 return batch.commit()
}
await assertFails(sendPower('CHARGING'))
await assertSucceeds(sendPower('BATTERY_LOW'))
await assertSucceeds(getDoc(doc(b,power)))
await assertFails(getDoc(doc(c,power)))
await assertFails(setDoc(doc(b,power),state))
await assertFails(setDoc(doc(a,power),{...state,percent:101}))
await assertFails(setDoc(doc(a,power),{...state,id:'prior'}))

await assertFails(setDoc(doc(a,pin),{...point(),travel:'CAR'}))
await assertFails(setDoc(doc(a,pin),{...point(),speed:10,travel:'arbitrary text'}))
await assertFails(setDoc(doc(b,pin),{...point(),speed:10,travel:'CAR'}))
await assertFails(setDoc(doc(a,pin),{...point(),speed:10,heading:400}))
await assertSucceeds(setDoc(doc(a,pin),{...point(),speed:10,heading:90,battery:81,travel:"CAR"}))
await assertSucceeds(updateDoc(doc(a,path),{shareBattery:false}))
await assertFails(getDoc(doc(b,power)))
await assertFails(sendPower('BATTERY_LOW'))
await assertSucceeds(updateDoc(doc(a,pin),{battery:deleteField()}))
await assertFails(setDoc(doc(a,pin),{...point(),battery:81}))
await assertFails(setDoc(doc(b,pin),point()))
await assertSucceeds(getDoc(doc(b,pin)))
await assertFails(getDoc(doc(c,pin)))
await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(),pin)))
await assertSucceeds(deleteDoc(doc(a,path)))
await assertFails(getDoc(doc(b,pin)))
await assertFails(setDoc(doc(a,pin),point()))
await assertSucceeds(setDoc(doc(a,path),{...grant,id:'g2',ongoing:false,until:Timestamp.fromMillis(Date.now()+300000)}))
await assertFails(getDoc(doc(b,pin)))
await assertSucceeds(setDoc(doc(a,pin),{...point(),id:'g2'}))
const stop=writeBatch(a)
stop.delete(doc(a,pin));stop.delete(doc(a,path))
await assertSucceeds(stop.commit())
await assertFails(getDoc(doc(b,pin)))
console.log('PASS: verification, membership, invites, sharing, isolation, revocation, regrant')
} finally { await env.cleanup() }
