// No network or records. These checks only exercise URL handling in memory.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { buildConfig } from '../scripts/portal-config.mjs';

const origin='https://'+randomUUID()+'.invalid:8443';
const base={lookupUrl:'',signIn:null,reads:{}};
const publicFields={lookupUrl:origin+'/search',authorizationEndpoint:origin+'/authorize',
  tokenEndpoint:origin+'/token',androidClientId:randomUUID()};
function parse(changes={},template=base) {
  return buildConfig(JSON.stringify({...publicFields,...changes}),template);
}
assert.equal(parse().lookupUrl,publicFields.lookupUrl);
assert.equal(parse().signIn.scope,'');
assert.equal(buildConfig('',base).signIn,null);
assert.deepEqual(buildConfig('',parse()),parse());
assert.throws(()=>buildConfig('{',base),/Invalid SU_ADMIN_CONNECTION/);
for(const entry of [
  {tokenEndpoint:undefined},{androidClientId:''},{scope:null},{lookupUrl:'http://example.invalid/'},
  {tokenEndpoint:origin.replace('8443','9443')+'/token'},{lookupUrl:origin+'/search?query=value'},
  {lookupUrl:origin+'/#fragment'},{authorizationEndpoint:origin.replace('://','://account@')},
  {clientSecret:randomUUID()},{cookie:randomUUID()},{password:randomUUID()},{access_token:randomUUID()},
  {reads:{}}
]) assert.throws(()=>parse(entry),/Invalid SU_ADMIN_CONNECTION/);
const mapped={...base,lookupUrl:publicFields.lookupUrl,reads:{profile:{enabled:true}}};
assert.throws(()=>parse({lookupUrl:origin+'/other'},mapped),/Invalid SU_ADMIN_CONNECTION/);
assert.deepEqual(parse({},mapped).reads,mapped.reads);
console.log('Connection configuration checks passed.');
