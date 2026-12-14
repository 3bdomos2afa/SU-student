import assert from 'node:assert/strict';
import {buildConfig} from './portal-config.mjs';
import { accessSync, constants, readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('../', import.meta.url)));
const read = path => readFileSync(path,'utf8');
const json = path => JSON.parse(read(path));
const app = json('app.json').expo;
const src = 'android/app/src/main/';
const manifest = read(src+'AndroidManifest.xml');
const gradle = read('android/app/build.gradle');
const catalog = json(src+'assets/catalog.json');
const profiles = json('eas.json').build;
const images = [app.icon,"./assets/images/splash-icon.png",app.android.adaptiveIcon.foregroundImage,app.android.adaptiveIcon.monochromeImage];
const names = ['unlock','search','connection','save','overview','services','status'];
const glyphs = new Set();
function png(path,size=0) {
  const bytes=readFileSync(path);
  assert.equal(bytes.subarray(0,8).toString('hex'),'89504e470d0a1a0a',path);
  const w=bytes.readUInt32BE(16),h=bytes.readUInt32BE(20);
  assert(size?w===size && h===size:w>=320 && h>=w,path);
  assert.equal(bytes.subarray(-8,-4).toString(),'IEND',path);
}
const portal=buildConfig(process.env.SU_ADMIN_CONNECTION);
if (!portal.signIn) console.warn('No bundled admin service. Direct lookup needs approved connection settings.');
if (process.argv.includes('--eas')) {
  assert(/^[0-9]{4}$/.test(process.env.SU_ADMIN_PIN??''),'Set SU_ADMIN_PIN as a four-digit Secret in the selected EAS environment.');
}
assert.equal(app.version,json('package.json').version);
assert.equal(app.version,json('package-lock.json').packages[''].version);
assert(gradle.includes("versionName '"+app.version+"'"));
assert(gradle.includes("applicationId '"+app.android.package+"'"));
assert.equal(Number(gradle.match(/versionCode\s+(\d+)/)[1]),app.android.versionCode);
assert(manifest.includes('android:versionCode="'+app.android.versionCode+'"'));
assert(manifest.includes('android:versionName="'+app.version+'"'));
assert(manifest.includes('android:scheme="'+app.scheme+'"'));
// EAS builds the checked-in Android project without Prebuild. Validate both configurations here.
assert.equal(app.android.package,app.scheme);
assert.equal(app.userInterfaceStyle,'light');
assert(manifest.includes('android:label="'+app.name+'"'));
assert(manifest.includes('android:icon="@mipmap/ic_launcher"'));
assert(manifest.includes('android:roundIcon="@mipmap/ic_launcher"'));
assert(manifest.includes('android:theme="@style/AppTheme"'));
const res=src+'res/';
const styles=read(res+'values/styles.xml');
assert(styles.includes('android:style/Theme.Material.Light.NoActionBar'));
assert(styles.includes('@drawable/launch'));
assert(read(res+'drawable/launch.xml').includes('@drawable/icon'));
assert(read(res+'values-v31/styles.xml').includes('@mipmap/ic_launcher'));
assert(read(res+'values/colors.xml').includes('name="launcher_violet">'+app.android.adaptiveIcon.backgroundColor+'</color>'));
assert.equal(app.icon,'./assets/images/icon.png');
assert.equal(app.android.adaptiveIcon.foregroundImage,'./assets/images/android-icon-foreground.png');
assert.equal(app.android.adaptiveIcon.monochromeImage,'./assets/images/android-icon-monochrome.png');
for (const version of [26,33]) {
  const launcher=read(res+'mipmap-anydpi-v'+version+'/ic_launcher.xml');
  assert(launcher.includes('@color/launcher_violet'));
  assert(launcher.includes('@drawable/launcher_mark'));
  if (version===33) assert(launcher.includes('@drawable/launcher_mono'));
}
for (const [svg,android] of [['splash-icon','icon'],['android-icon-foreground','launcher_mark'],['android-icon-monochrome','launcher_mono']]) {
  const native=read(res+'drawable/'+android+'.xml');
  assert(native.includes('android:viewportWidth="108"'));
  if (!process.argv.includes('--eas') && process.argv.includes('--gallery')) {
    const artwork=read('assets/images/'+svg+'.svg');
    for (const shape of artwork.matchAll(/<path d="([^"]+)"/g)) assert(native.includes('android:pathData="'+shape[1]+'"'),svg);
  }
}
assert(!manifest.includes('android:debuggable="true"'));
assert(!manifest.includes('Gallery'));
assert.equal(profiles.preview.android.buildType,'apk');
assert.equal(profiles.production.android.buildType,'app-bundle');
for (const profile of ['preview','production']) {
  assert.equal(profiles[profile].environment,profile);
  assert(!profiles[profile].env?.SU_ADMIN_PIN);
}
accessSync('android/gradlew',constants.X_OK);
for (const f of ['android/gradle/wrapper/gradle-wrapper.jar','scripts/GeneratePin.java',
  src+'assets/Alexandria.ttf','config/portal-reads.json',src+'res/drawable/icon.xml',
  src+'res/mipmap-anydpi-v26/ic_launcher.xml',src+'res/mipmap-anydpi-v33/ic_launcher.xml']) accessSync(f);
for (const f of images) png(f,1024);
assert.equal(catalog.groups.length,25);
for (const [key,label,icon] of catalog.groups) {
  assert(label && !names.includes(key),key);
  assert(!glyphs.has(icon),icon);
  accessSync(src+'res/drawable/ic_'+icon.replaceAll('-','_')+'.xml');
  glyphs.add(icon);
  names.push(key);
  const group=catalog.guide[key];
  assert(group.summary && group.fields.length>=3 && group.fields.every(Boolean),key);
}
if (process.argv.includes('--gallery')) {
  const dir='docs/screens/';
  const entries=readdirSync(dir).filter(f=>f.endsWith('.png'));
  assert.deepEqual(entries.sort(),names.map(n=>n+'.png').sort());
  for (const file of entries) png(dir+file);
  console.log(entries.length+' Android screenshots verified.');
}
console.log('SU++ '+app.version+' ('+app.android.versionCode+'), '+images.length+' Expo images, '+glyphs.size+' service icons, APK and AAB profiles verified.');
