// EAS and local Android builds consume the same public, read-only configuration.
import {mkdirSync,readFileSync,writeFileSync} from 'node:fs';
import {dirname,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const keys=['lookupUrl','authorizationEndpoint','tokenEndpoint','androidClientId','scope'];
const source=new URL('../config/portal-reads.json',import.meta.url);
const invalid=()=>{throw new Error('Invalid SU_ADMIN_CONNECTION. Use only the documented public HTTPS settings.');};

function address(raw) {
  if (typeof raw!=='string'||!/^https:\/\/[a-z0-9.-]+(?::[1-9]\d{0,4})?(?:\/[a-z0-9_./~!$&'()*+,;=:@%-]*)?$/i.test(raw)) invalid();
  let url;
  try { url=new URL(raw); } catch { invalid(); }
  if (url.username||url.password||url.port==='0'||url.search||url.hash||/%(?![\da-f]{2})/i.test(raw)) invalid();
  return url.origin;
}

export function buildConfig(raw,base=JSON.parse(readFileSync(source,'utf8'))) {
  const {lookupUrl,signIn,reads}=base;
  if (lookupUrl) address(lookupUrl);
  if (!raw?.trim() && !signIn) return {lookupUrl,signIn:null,reads};
  let values;
  try { values=raw?.trim()?JSON.parse(raw):{...signIn,lookupUrl}; } catch { invalid(); }
  if (!values||typeof values!=='object'||Object.keys(values).some(key=>!keys.includes(key))) invalid();
  const {lookupUrl:lookup,authorizationEndpoint,tokenEndpoint,androidClientId,scope=''}=values;
  const origin=address(lookup);
  if (origin!==address(authorizationEndpoint)||origin!==address(tokenEndpoint)) invalid();
  if (typeof androidClientId!=='string'||!/^[-a-z0-9._~:@+]{1,512}$/i.test(androidClientId)) invalid();
  if (typeof scope!=='string'||scope.length>512||!/^[\x21\x23-\x5b\x5d-\x7e ]*$/.test(scope)) invalid();
  // Compiled read routes must stay attached to their reviewed lookup URL.
  if (lookupUrl!==lookup && Object.values(reads).some(route=>route?.enabled)) invalid();
  return {lookupUrl:lookup,signIn:{authorizationEndpoint,tokenEndpoint,androidClientId,scope},reads};
}

if (process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)) {
  const target=process.argv[2];
  const result=process.argv.includes('--gallery')
    ? {lookupUrl:'',signIn:null,reads:{}}
    : buildConfig(process.env.SU_ADMIN_CONNECTION);
  mkdirSync(dirname(target),{recursive:true});
  writeFileSync(target,JSON.stringify(result)+'\n');
  console.log(result.signIn?'University connection configured.':'No university connection in this build.');
}
