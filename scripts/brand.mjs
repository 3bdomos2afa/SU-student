// Vector sources for the Android and Expo variants. Run manually with Node and Inkscape.
import { writeFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('../', import.meta.url)));
const res = 'android/app/src/main/res/';
const images = 'assets/images/';
const violet = '#6544E9';
const lime = '#D6F77E';
const paths = [
  ['#FFFFFF', 8.2, 'M38 41 C32 35 17 36 17 46 C17 56 39 51 39 63 C39 74 22 75 15 68'],
  ['#FFFFFF', 8.2, 'M51 38 V60 C51 77 75 77 75 60 V49'],
  [lime, 5.8, 'M68 30 H82 M75 23 V37 M83 45 H97 M90 38 V52']
];
const write = (path, content) => writeFileSync(path, content.replace(/[ \t]+$/gm,'')+'\n');
const attrs = 'xmlns:android="http://schemas.android.com/apk/res/android"';
const background = '<defs><linearGradient id="v" x2=".85" y2="1"><stop stop-color="#A28AFB"/><stop offset=".58" stop-color="#6947ED"/><stop offset="1" stop-color="#4F2ACC"/></linearGradient></defs>';
const tile = 'M30,0 H78 Q108,0 108,30 V78 Q108,108 78,108 H30 Q0,108 0,78 V30 Q0,0 30,0 Z';
function draw(name,scale,base,mono=false) {
  const shapes = paths.map(([color,width,d]) => `<path d="${d}" stroke-width="${width}" stroke="${mono?'#FFFFFF':color}"/>`).join('\n    ');
  write(images+name+'.svg',`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="1024" height="1024">
  ${base ? background + (base==='square'?'<rect width="108" height="108" fill="url(#v)"/>':'<path d="'+tile+'" fill="url(#v)"/>') : ''}
  <g fill="none" stroke-linecap="round" stroke-linejoin="round" transform="translate(54 54) scale(${scale}) translate(-54 -54)">
    ${shapes}
  </g>
</svg>`);
  execFileSync('inkscape',[images+name+'.svg','-o',images+name+'.png','-w','1024','-h','1024']);
}
function vector(name,scale,base,mono=false) {
  const strokes=paths.map(([color,width,d])=>`        <path android:strokeColor="${mono?'#FFFFFF':color}" android:strokeWidth="${width}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="${d}"/>`).join('\n');
  write(res+'drawable/'+name+'.xml',`<vector ${attrs} xmlns:aapt="http://schemas.android.com/aapt" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
${base?`    <path android:pathData="${tile}">
        <aapt:attr name="android:fillColor">
            <gradient android:startX="0" android:startY="0" android:endX="92" android:endY="108">
                <item android:offset="0" android:color="#A28AFB"/>
                <item android:offset="0.58" android:color="#6947ED"/>
                <item android:offset="1" android:color="#4F2ACC"/>
            </gradient>
        </aapt:attr>
    </path>\n`:''}    <group android:pivotX="54" android:pivotY="54" android:scaleX="${scale}" android:scaleY="${scale}">
${strokes}
    </group>
</vector>`);
}
draw('icon',.91,'square');
draw('splash-icon',.91,'rounded');
draw('android-icon-foreground',.68,false);
draw('android-icon-monochrome',.68,false,true);
vector('icon',.91,true);
vector('launcher_mark',.68,false);
vector('launcher_mono',.68,false,true);
write(res+'values/colors.xml','<resources><color name="launcher_violet">'+violet+'</color></resources>');
for (const version of [26,33]) write(res+'mipmap-anydpi-v'+version+'/ic_launcher.xml',`<adaptive-icon ${attrs}>
    <background android:drawable="@color/launcher_violet"/>
    <foreground android:drawable="@drawable/launcher_mark"/>${version===33?'\n    <monochrome android:drawable="@drawable/launcher_mono"/>':''}
</adaptive-icon>`);
