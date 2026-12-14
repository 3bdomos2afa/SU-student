// Generate the GitHub index and optionally one offline HTML file with embedded PNGs.
import {readFileSync,writeFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
process.chdir(fileURLToPath(new URL('../../',import.meta.url)));
const read=path=>readFileSync(path,'utf8');
const catalog=JSON.parse(read('android/app/src/main/assets/catalog.json'));
const pages=[
  ['unlock','فتح التطبيق','رمز الفتح يحمي الواجهة على الجهاز.'],
  ['search','البحث عن طالب','ابحث بالبريد الجامعي أو اختر اسمًا من قائمة المحفوظين بعد ربط حساب الإدارة.'],
  ['connection','دخول الإدارة','توضّح الشاشة حالة الخدمة عند غياب الربط. بعد التفعيل يفتح التطبيق صفحة الدخول الرسمية مباشرة.'],
  ['save','حفظ طالب','احفظ الاسم والبريد على الجهاز لتسهيل البحث في المرات القادمة.'],
  ['overview','دليل الخدمات','تصفّح الأقسام المتاحة قبل اختيار الطالب.'],
  ['status','حالة الربط','راجع إعدادات الخدمة وعدد الطلبات الإضافية المفعّلة.'],
  ['services','كل الخدمات','مرّر داخل الصورة لمراجعة قائمة الأقسام الأكاديمية كاملة.'],
  ...catalog.groups.map(([id,name])=>[id,name,catalog.guide[id].summary])
];
const script=list=>'const screens='+JSON.stringify(list,null,2)+';\n';
writeFileSync('docs/screens.js',script(pages));
const lines=['# شاشات SU++ على أندرويد','','الصور مأخوذة من التطبيق في حالة عدم اختيار طالب. تعرض صفحات الدليل أسماء الحقول المتوقعة. يعتمد محتوى السجلات بعد الدخول على الصلاحيات ورد الجامعة.','','افتح `index.html` بعد تنزيل المشروع لتصفّح المعرض بدون اتصال، أو اضغط على اسم أي شاشة أدناه.','','| الشاشة | المحتوى |','| --- | --- |'];
for(const [id,title,description] of pages) lines.push('| ['+title+'](screens/'+id+'.png) | '+description+' |');
writeFileSync('docs/README.md',lines.join('\n')+'\n');
if (process.argv[2]) {
  const uri=(path,type='image/png')=>'data:'+type+';base64,'+readFileSync(path).toString('base64');
  const images=pages.map(([id,...rest])=>[id,...rest,uri('docs/screens/'+id+'.png')]);
  const single=read('docs/index.html')
    .replace('../android/app/src/main/assets/Alexandria.ttf',uri('android/app/src/main/assets/Alexandria.ttf','font/ttf'))
    .replace('../assets/images/splash-icon.png',uri('assets/images/splash-icon.png'))
    .replace('<script src="screens.js"></script>','<script>'+script(images)+'</script>')
    .replace('</html>','<!--\n'+read('android/app/src/main/assets/Alexandria-OFL.txt').replaceAll('--','—')+'\n-->\n</html>');
  writeFileSync(process.argv[2],single);
}
console.log(pages.length+' screens indexed.');
