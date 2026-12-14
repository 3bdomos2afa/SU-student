package eg.suplus.admin;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import static eg.suplus.admin.Records.*;

public final class MainActivity extends Ui {
    private static final int EMAIL=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Vault vault;
    private AdminApi api;
    private Records records;
    private ReadPlan plan;
    private final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable expiryCheck=this::checkExpiry;
    private BrowserLogin pending;
    private JSONObject loginSettings=new JSONObject();
    private JSONObject contacts=new JSONObject(), selected;
    private String endpoint="", query="", tab="", previous="";
    private EditText search;
    private int task;
    private boolean loading;
    private AlertDialog progress;
    private AlertDialog sheet;
    private AlertDialog notice;
    private PinPad pinPad;
    private boolean unlocked;
    private int generation;
    private String redirect;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        vault=new Vault(this);
        api=new AdminApi(vault);
        if (Intent.ACTION_VIEW.equals(getIntent().getAction())) {
            setIntent(new Intent());
            message("ابدأ تسجيل الدخول مرة تانية من ربط الإدارة.");
        }
        try {
            records=new Records(AdminApi.readLimited(getAssets().open("catalog.json")));
            plan=new ReadPlan(AdminApi.readLimited(getAssets().open("portal-reads.json")));
        } catch (Exception error) {
            message("تعذّر قراءة ملفات التطبيق.");
            return;
        }
        lock();
    }

    private void lock() {
        timer.removeCallbacks(expiryCheck);
        unlocked=false;
        ++generation;
        ++task;
        api.cancel();
        end();
        if (sheet!=null) sheet.dismiss();
        if (notice!=null) notice.dismiss();
        sheet=null;
        notice=null;
        progress=null;
        if (pinPad!=null) pinPad.dispose();
        search=null;
        selected=null;
        contacts=new JSONObject();
        loginSettings=new JSONObject();
        endpoint=query=tab=previous="";
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(),0);
        pinPad=new PinPad(this,worker,()->{
            pinPad=null;
            unlocked=true;
            secure(true);
            restore();
        });
    }

    @Override protected void onStop() {
        if (!isFinishing()) lock();
        super.onStop();
    }

    @Override public boolean onKeyDown(int keyCode,KeyEvent event) {
        if (pinPad!=null && pinPad.handle(keyCode)) return true;
        return super.onKeyDown(keyCode,event);
    }

    private void secure(boolean enabled) {
        if (enabled) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private boolean alive() { return unlocked && !isDestroyed() && !isFinishing(); }
    private void message(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
    private void error(String s) {
        notice=new AlertDialog.Builder(this).setMessage(s).setPositiveButton("حسنًا",null).show();
    }

    private void restore() {
        int current=generation;
        screen();
        add(page,centered("SU++",30,PURPLE),48);
        worker.execute(()->{
            try {
                String url=vault.read("connection"), stored=vault.read("contacts");
                JSONObject profile=url.isEmpty()?new JSONObject():new JSONObject(url);
                boolean active=!profile.optString("token").isEmpty();
                profile.remove("token");
                profile.remove("ref");
                String server=profile.optString("url");
                JSONObject state=new JSONObject(stored.isEmpty()?"{}":stored);
                runOnUiThread(()->{
                    if (!alive() || current!=generation) return;
                    contacts=state;
                    loginSettings=profile;
                    endpoint=active?server:"";
                    home();
                    if (redirect!=null) {
                        String callback=redirect;
                        redirect=null;
                        completeLogin(callback);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(()->{ if (alive() && current==generation) notice=new AlertDialog.Builder(this)
                    .setMessage("تعذّر فتح البيانات المشفّرة.")
                    .setPositiveButton("إعادة المحاولة",(d,w)->restore())
                    .setNegativeButton("إغلاق",(d,w)->finish()).show(); });
            }
        });
    }

    private void begin(String title,boolean cancelable) {
        loading=true;
        progress=new AlertDialog.Builder(this).setMessage(title).setCancelable(cancelable).create();
        if (cancelable) {
            progress.setButton(AlertDialog.BUTTON_NEGATIVE,"إلغاء",(d,w)->progress.cancel());
            progress.setOnCancelListener(d->{ ++task; api.cancel(); loading=false; });
        }
        progress.show();
    }

    private void end() {
        loading=false;
        if (progress!=null) progress.dismiss();
    }

    private void save(JSONObject names) {
        if (loading || !unlocked) return;
        int current=generation;
        begin("جارٍ الحفظ…",false);
        worker.execute(()->{
            try {
                vault.write("contacts",names.length()==0 ? "" : names.toString());
                runOnUiThread(()->{
                    if (!alive() || current!=generation) return;
                    end();
                    contacts=names;
                    if (selected==null) home(); else overview();
                });
            } catch (Exception e) {
                runOnUiThread(()->{ if (alive() && current==generation) {end(); error("تعذّر حفظ التغييرات على الجهاز.");} });
            }
        });
    }

    private void home() {
        timer.removeCallbacks(expiryCheck);
        if (!unlocked) return;
        selected=null;
        tab="";
        screen();
        secure(true);
        LinearLayout top=layout(true);
        flex(top,brand(),0);
        String source=endpoint.isEmpty()?"ربط الإدارة":"إعدادات الربط";
        top.addView(button(source,"settings",WHITE,INK,this::settings));
        top.addView(new Space(this),dp(7),1);
        top.addView(iconButton("shield-check","قفل التطبيق",this::lock));
        add(page,top,0);

        LinearLayout hero=tile(PURPLE,28,19);
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff8263f9,0xff6847f1,0xff5635da});
        gradient.setCornerRadius(dp(28));
        hero.setBackground(gradient);
        pad(hero,18,18);
        LinearLayout intro=layout(true), copy=layout(false);
        add(copy,txt("البحث عن طالب",22,WHITE,true),0);
        add(copy,txt("اكتب البريد الجامعي لعرض ملف الطالب الأكاديمي.",13,WHITE,false),7);
        flex(intro,copy,0);
        intro.addView(badge(),dp(98),dp(94));
        add(hero,intro,0);
        search=input("البريد الجامعي للطالب",EMAIL,query);
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(icon("mail",MUTED,21).getDrawable(),null,null,null);
        search.setCompoundDrawablePadding(dp(10));
        search.setOnFocusChangeListener((v,focused)->{ if (focused) secure(true); });
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,action,event)->{
            if (action==EditorInfo.IME_ACTION_SEARCH || action==EditorInfo.IME_ACTION_DONE) {
                lookup(v.getText().toString()); return true;
            }
            return false;
        });
        add(hero,search,16);
        LinearLayout go=button("فتح ملف الطالب","arrow-left",LIME,INK,()->lookup(search.getText().toString()));
        go.setMinimumHeight(dp(52));
        add(hero,go,12);
        add(page,hero,18);
        LinearLayout heading=layout(true);
        flex(heading,txt("الطلاب المحفوظون"+(contacts.length()==0?"":"  "+contacts.length()),17,INK,true),0);
        heading.addView(button("إضافة","plus",TONES[0],PURPLE,()->edit(null)));
        add(page,heading,21);
        if (contacts.length()==0) {
            LinearLayout empty=tile(WHITE,23,22);
            empty.setGravity(Gravity.CENTER);
            ImageView bookmark=pad(icon("bookmark",PURPLE,44),10,10);
            bookmark.setBackground(bg(TONES[0],18));
            empty.addView(bookmark);
            add(empty,centered("لسه مفيش طلاب محفوظين",15,INK),12);
            TextView hint=txt("احفظ اسم الطالب وإيميله عشان تفتح ملفه بضغطة.",12,MUTED,false);
            hint.setGravity(Gravity.CENTER);
            add(empty,hint,6);
            add(page,empty,10);
        }
        int index=0;
        for (String address:keys(contacts)) {
            String name=contacts.optString(address);
            LinearLayout line=person(name,address,index++);
            line.addView(iconButton("more","تعديل "+name,()->edit(address)));
            tap(line,()->lookup(address));
            add(page,line,9);
        }
        if (endpoint.isEmpty()) {
            LinearLayout link=pad(layout(true),14,14);
            link.setBackground(bg(WHITE,21));
            ImageView lock=pad(icon("shield-check",ACCENTS[1],44),10,10);
            lock.setBackground(bg(TONES[1],16));
            link.addView(lock);
            LinearLayout info=layout(false);
            add(info,txt("إعداد البحث المباشر",14,INK,true),0);
            add(info,txt("اربط حساب الإدارة لعرض السجلات.",12,MUTED,false),4);
            flex(link,info,11);
            link.addView(icon("chevron-left",MUTED,20));
            tap(link,this::settings);
            add(page,link,15);
        }
    }

    private LinearLayout person(String name,String email,int color) {
        LinearLayout line=pad(layout(true),13,13);
        line.setBackground(bg(WHITE,21));
        TextView first=centered(name.isEmpty()?"":name.substring(0,1),18,ACCENTS[color%5]);
        first.setBackground(bg(TONES[color%5],22));
        line.addView(first,dp(43),dp(43));
        LinearLayout info=layout(false);
        add(info,txt(name,15,INK,true),0);
        TextView address=txt(email,11,MUTED,false);
        address.setTextDirection(View.TEXT_DIRECTION_LTR);
        add(info,address,3);
        flex(line,info,10);
        return line;
    }

    private AlertDialog dialog(String title, LinearLayout body) {
        ScrollView host=new ScrollView(this);
        host.addView(pad(body,20,16));
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(host)
            .setNegativeButton("إغلاق",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet=d;
        d.show();
        return d;
    }

    private void confirm(String prompt, Runnable onYes) {
        notice=new AlertDialog.Builder(this).setMessage(prompt).setPositiveButton("تأكيد",(d,w)->onYes.run())
            .setNegativeButton("إلغاء",null).show();
    }

    private void edit(String old) {
        String prev=old==null?"":old;
        String initial=selected==null?search.getText().toString():field(selected,"email");
        String label=contacts.has(prev)?contacts.optString(prev):field(selected,"name");
        LinearLayout body=layout(false);
        EditText name=input("اسم الطالب",InputType.TYPE_CLASS_TEXT,label);
        EditText mail=input("البريد الجامعي",EMAIL,prev.isEmpty()?initial:prev);
        mail.setEnabled(selected==null);
        add(body,txt("الاسم في المحفوظين",13,MUTED,true),0);
        add(body,name,4);
        add(body,txt("البريد الجامعي",13,MUTED,true),10);
        add(body,mail,4);
        AlertDialog d=dialog(contacts.has(prev)?"تعديل الطالب":"حفظ طالب",body);
        add(body,button("حفظ الطالب","bookmark",PURPLE,WHITE,()->{
            try {
                String address=email(mail.getText().toString());
                String text=name.getText().toString().trim();
                if (text.isEmpty() || text.length()>80) {name.setError("اكتب من ١ إلى ٨٠ حرف."); return;}
                if (!address.equals(prev) && contacts.has(address)) {mail.setError("البريد محفوظ بالفعل."); return;}
                JSONObject next=new JSONObject(contacts.toString());
                next.remove(prev);
                next.put(address,text);
                d.dismiss();
                save(next);
            } catch (Exception ex) {mail.setError("راجع البريد الجامعي.");}
        }),14);
        if (contacts.has(prev)) add(body,button("إزالة من المحفوظين",null,WHITE,RED,()->confirm(
            "هيتم حذف الاسم والإيميل من القائمة فقط.",()->{
                try {
                    JSONObject next=new JSONObject(contacts.toString());
                    next.remove(prev);
                    d.dismiss();
                    save(next);
                } catch (Exception e) {error("تعذّر تعديل المحفوظين.");}
            })),8);
    }

    private void settings() { settings(false); }

    private void settings(boolean resumeLookup) {
        pending=null;
        LinearLayout body=layout(false);
        AlertDialog d=dialog("ربط الإدارة",body);
        add(body,txt("اعتماد الإدارة",16,INK,true),2);
        add(body,txt("اربط حساب الإدارة مرة واحدة. يُستخدم البريد للبحث فقط بعد التحقق من صلاحياتك.",13,MUTED,false),6);
        String configured=endpoint.isEmpty()?loginSettings.optString("url",plan.lookupUrl):endpoint;
        EditText url=input("رابط البحث الآمن HTTPS",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI,configured);
        add(body,txt("رابط البحث الرسمي للقراءة فقط",12,MUTED,true),14);
        add(body,url,5);
        add(body,button("عندي رمز وصول من الإدارة","shield-check",TONES[0],PURPLE,()->{
            d.dismiss();
            tokenSettings(resumeLookup,value(url));
        }),10);
        int configuredReads=plan.count(configured);
        add(body,txt(configuredReads==0?"هيظهر محتوى رد البحث فقط. طلبات الأقسام المنفصلة غير مفعّلة.":"عدد طلبات الأقسام الموثّقة للعنوان المحفوظ "+configuredReads,12,MUTED,false),8);
        add(body,txt("أو سجّل الدخول من المتصفح",14,INK,true),16);
        LinearLayout options=layout(false);
        add(body,options,2);
        EditText authorization=configField(options,"رابط التفويض","authorizationEndpoint");
        EditText exchange=configField(options,"رابط إصدار الرمز","tokenEndpoint");
        EditText client=configField(options,"معرّف تطبيق أندرويد","androidClientId");
        EditText scope=configField(options,"الصلاحيات المطلوبة إن وجدت","scope");
        if (loginSettings.has("authorizationEndpoint")) {
            options.setVisibility(View.GONE);
            add(body,button("تعديل إعدادات الدخول","settings",WHITE,PURPLE,()->
                options.setVisibility(options.getVisibility()==View.GONE?View.VISIBLE:View.GONE)),6);
        }
        add(body,button("متابعة في المتصفح","arrow-left",PURPLE,WHITE,()->{
            try {
                BrowserLogin request=new BrowserLogin(value(url),value(authorization),value(exchange),
                    value(client),value(scope),resumeLookup?query:"",SystemClock.elapsedRealtime());
                Intent browser=new Intent(Intent.ACTION_VIEW,Uri.parse(request.authorize()));
                browser.addCategory(Intent.CATEGORY_BROWSABLE);
                pending=request;
                startActivity(browser);
                d.dismiss();
            } catch (IllegalArgumentException e) {
                pending=null;
                options.setVisibility(View.VISIBLE);
                error(e.getMessage());
            } catch (Exception e) {
                pending=null;
                error("تعذّر فتح المتصفح على الجهاز.");
            }
        }),12);
        if (!endpoint.isEmpty()) add(body,button("فصل الاتصال ومسح رمز الوصول",null,WHITE,RED,()->{
            if (!api.configure("","")) {error("تعذّر فصل السيرفر."); return;}
            loginSettings=new JSONObject();
            endpoint=""; query=""; d.dismiss(); home();
        }),8);
    }

    private EditText configField(LinearLayout box,String label,String key) {
        add(box,txt(label,12,MUTED,true),8);
        EditText edit=input(key,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI,loginSettings.optString(key));
        edit.setTextDirection(View.TEXT_DIRECTION_LTR);
        add(box,edit,2);
        return edit;
    }

    private String value(EditText edit) { return edit.getText().toString().trim(); }

    private void tokenSettings(boolean resumeLookup,String initial) {
        LinearLayout body=layout(false);
        AlertDialog d=dialog("ربط برمز الإدارة",body);
        EditText url=input("رابط البحث الآمن HTTPS",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI,initial);
        EditText token=input("رمز وصول الأدمن",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,"");
        add(body,txt("أدخل رمزًا مخصصًا لواجهة البحث من الإدارة. لا تدخل كلمة مرورك هنا.",13,MUTED,false),4);
        add(body,url,10);
        add(body,token,8);
        add(body,button("حفظ الاتصال",null,PURPLE,WHITE,()->{
            String address=url.getText().toString().trim();
            if (address.isEmpty() || !api.configure(address,token.getText().toString().trim())) {
                error("أدخل رابط HTTPS صالح ورمز وصول من ١٢ حرف على الأقل."); return;
            }
            loginSettings=new JSONObject();
            endpoint=address;
            d.dismiss();
            home();
            if (resumeLookup) lookup(query);
            else message("تم حفظ الإعدادات. هيتم التحقق عند أول بحث.");
        }),10);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!Intent.ACTION_VIEW.equals(intent.getAction()) || loading || pending==null) return;
        if (!unlocked) {
            String url=intent.getDataString();
            if (url!=null && url.length()<=12288) redirect=url;
            return;
        }
        completeLogin(intent.getDataString());
    }

    private void completeLogin(String callback) {
        if (!unlocked || pending==null) return;
        int current=generation;
        BrowserLogin request=pending;
        long now=SystemClock.elapsedRealtime();
        if (request.expired(now)) {
            pending=null;
            message("انتهت مهلة الدخول. حاول مرة تانية.");
            return;
        }
        String form=request.exchangeBody(callback,now);
        if (form==null) return;
        pending=null;
        if (form.isEmpty()) { message("لم يكتمل تسجيل الدخول."); return; }
        begin("جارٍ التحقق من الدخول…",false);
        worker.execute(()->{
            try {
                JSONObject profile=request.profile();
                api.exchange(request,form);
                runOnUiThread(()->{
                    if (!alive() || current!=generation) return;
                    end();
                    loginSettings=profile;
                    endpoint=request.searchUrl;
                    query=request.resumeAddress;
                    home();
                    if (!query.isEmpty()) lookup(query);
                    else message("تم تسجيل الدخول. صلاحية كل سجل بيتحقق منها السيرفر عند البحث.");
                });
            } catch (Exception | StackOverflowError e) {
                runOnUiThread(()->{
                    if (!alive() || current!=generation) return;
                    end();
                    error("تعذّر إتمام الدخول. راجع إعدادات تطبيق الإدارة وصلاحياته.");
                });
            }
        });
    }

    private void lookup(String raw) {
        if (loading || !unlocked) return;
        pending=null;
        String address;
        try { address=email(raw); }
        catch (IllegalArgumentException ex) {error(ex.getMessage()); return;}
        query=address;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(),0);
        if (endpoint.isEmpty()) {
            settings(true);
            return;
        }
        int id=++task;
        int ticket=api.ticket();
        begin("جارٍ فتح الملف…",true);
        worker.execute(()->{
            try {
                JSONObject record=api.fetch(records,plan,address,ticket,key->runOnUiThread(()->{
                    if (alive() && task==id && loading && progress!=null)
                        progress.setMessage("جارٍ تحميل "+sectionName(key)+"…");
                }));
                runOnUiThread(()->{
                    if (!alive() || id!=task) return;
                    end(); selected=record; checkExpiry(); if (selected!=null) overview();
                });
            } catch (Exception | StackOverflowError ex) {
                runOnUiThread(()->{
                    if (!alive() || id!=task) return;
                    end(); home();
                    if (ex instanceof PortalFlow.Expired) {
                        requireLogin();
                        return;
                    }
                    error(ex instanceof IllegalArgumentException ? ex.getMessage() : "تعذّر استرجاع بيانات الطالب. راجع مصدر البيانات.");
                });
            }
        });
    }

    private void requireLogin() {
        if (sheet!=null) sheet.dismiss();
        if (notice!=null) notice.dismiss();
        if (!endpoint.isEmpty()) {
            try { loginSettings.put("url",endpoint); } catch (org.json.JSONException ignored) { }
        }
        endpoint="";
        home();
        notice=new AlertDialog.Builder(this).setMessage(PortalFlow.EXPIRED)
            .setPositiveButton("إعادة الدخول",(d,w)->settings(true))
            .setNegativeButton("إلغاء",null).show();
    }

    private void checkExpiry() {
        timer.removeCallbacks(expiryCheck);
        if (!alive() || selected==null) return;
        long deadline=selected.optJSONObject("session").optLong("expiresAt",Long.MAX_VALUE);
        if (deadline==Long.MAX_VALUE) return;
        long left=deadline-System.currentTimeMillis();
        if (left<=0) {
            ++task;
            api.cancel();
            end();
            requireLogin();
        } else timer.postDelayed(expiryCheck,Math.min(left,60000));
    }

    private void nav() {
        LinearLayout row=pad(layout(true),8,10);
        row.setBackground(bg(WHITE,24));
        String[] icons={"house","layout-grid","calendar","log-out"};
        String[] labels={"الرئيسية","الخدمات","الجدول","تبديل الطالب"};
        String[] tabs={"home","services","schedule","switch"};
        Runnable[] actions={this::overview,this::services,()->section("schedule"),this::leave};
        for (int i=0;i<4;i++) {
            boolean active=tabs[i].equals(tab);
            int ink=active?WHITE:INK;
            LinearLayout item=tile(active?PURPLE:WHITE,16,6);
            item.setGravity(Gravity.CENTER);
            item.addView(icon(icons[i],ink,21));
            add(item,centered(labels[i],10,ink),4);
            tap(item,actions[i]);
            flex(row,item,0);
        }
        root.addView(row,FILL,WRAP);
    }

    private void leave() { query=""; home(); }

    private String pretty(String key,Object value) {
        String raw=text(value);
        if (value instanceof Boolean) return Boolean.TRUE.equals(value)?"نعم":"لا";
        if (key.matches("(?i)c?gpa")) {
            try { return formatNumber(Double.parseDouble(raw)); } catch (Exception ignored) {}
        }
        if (key.matches("(?i).*percent.*") && raw.matches("\\d+(\\.\\d+)?")) return raw+"%";
        if (raw.matches("\\d{4}-\\d\\d-\\d\\dT.*")) return raw.substring(0,10);
        if (raw.matches("\\d\\d:\\d\\d:\\d\\d")) return raw.substring(0,5);
        return records.translations.optString(raw,raw);
    }

    private JSONArray group(String key) {
        for (int i=0;i<records.groups.length();i++) {
            JSONArray g=records.groups.optJSONArray(i);
            if (key.equals(g.optString(0))) return g;
        }
        throw new IllegalArgumentException();
    }

    private String sectionName(String key) {
        return "lookup".equals(key)?"ملف الطالب":group(key).optString(1);
    }

    private JSONObject result(String section) {
        return selected.optJSONObject("normalized").optJSONObject(section);
    }

    private String stateLabel(String state) {
        switch (state) {
            case "success": return "عرض البيانات";
            case "empty": return "رد فارغ";
            case "partial": return "بيانات جزئية";
            case "forbidden": return "صلاحية غير كافية";
            case "not_found": return "مسار أو معرّف غير صحيح";
            case "missing_id": return "معرّف ناقص";
            case "skipped": return "طلب متخطّى";
            case "disabled": return "الطلب غير مفعّل";
            case "parse_error": return "تنسيق غير معروف";
            case "network_error": return "تعذّر الاتصال";
            case "portal_error": case "http_error": return "خطأ من البوابة";
            default: return "غير مرفق في الرد";
        }
    }

    private void report() {
        LinearLayout body=layout(false);
        dialog("تفاصيل البحث",body);
        JSONObject session=selected.optJSONObject("session");
        String time=field(session,"fetchedAt");
        add(body,txt("آخر بحث",12,MUTED,true),3);
        add(body,txt(time,12,INK,false),3);
        if (field(session,"studentId").isEmpty()) add(body,txt(PortalFlow.MISSING_STUDENT,13,RED,true),8);
        JSONArray list=selected.optJSONArray("requests");
        add(body,txt("طلبات البوابة",16,INK,true),15);
        for (int i=0;i<list.length();i++) {
            JSONObject row=list.optJSONObject(i);
            int code=row.optInt("httpCode");
            String state=field(row,"status");
            String label=state.equals("success")?"تم الاستلام":stateLabel(state);
            add(body,txt(join(sectionName(field(row,"section")),code>0?"HTTP "+code:"",label),12,
                    state.equals("success")?ACCENTS[1]:RED,true),9);
            if (present(row.opt("message"))) add(body,txt(field(row,"message"),12,MUTED,false),2);
        }
        for (String key:ReadPlan.ORDER) {
            JSONObject item=result(key);
            String status=field(item,"status");
            if (status.equals("disabled") || status.equals("missing_id") || status.equals("skipped") || status.equals("partial"))
                add(body,txt(join(sectionName(key),field(item,"message")),12,MUTED,false),9);
        }
    }

    private String score(JSONObject academic,String key) {
        return present(academic.opt(key))?pretty(key,academic.opt(key)):"—";
    }

    private static String join(String... parts) {
        StringBuilder result=new StringBuilder();
        for (String value:parts) if (!value.isEmpty()) {
            if (result.length()>0) result.append(" · ");
            result.append(value);
        }
        return result.toString();
    }

    private void overview() {
        secure(true);
        tab="home";
        screen();
        String email=field(selected,"email");
        LinearLayout heading=person(field(selected,"name"),email,0);
        heading.addView(iconButton(contacts.has(email)?"square-pen":"bookmark","حفظ أو تعديل الطالب",()->edit(email)));
        heading.addView(iconButton("refresh-cw","تحديث",()->{
            lookup(email);
        }));
        add(page,heading,0);
        JSONObject profile=result("profile").optJSONObject("data");
        String info=join(field(profile,"student_code"),field(profile,"major","department"),field(profile,"level"));
        add(page,button(info.isEmpty()?"الملف الأكاديمي":info,"chevron-left",BG,PURPLE,()->section("profile")),3);
        JSONObject academic=result("academic").optJSONObject("data");
        LinearLayout progress=tile(PURPLE,25,20);
        add(progress,txt("التقدّم الدراسي",13,LIME,true),0);
        String earned=field(academic,"completed_hours");
        String left=field(academic,"remaining_hours");
        add(progress,txt(earned.isEmpty()?"المعدل الدراسي":"اجتاز "+earned+" ساعة",20,WHITE,true),6);
        try {
            double done=Double.parseDouble(earned),remaining=Double.parseDouble(left);
            if (done>=0 && remaining>=0 && done+remaining>0) {
                ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(LIME));
                bar.setProgress((int)Math.round(100*done/(done+remaining)));
                add(progress,bar,7);
                add(progress,txt("متبقي "+left+" ساعة",12,WHITE,false),2);
            }
        } catch (NumberFormatException ignored) {}
        TextView scores=txt("CGPA  "+score(academic,"cgpa")+"     |     GPA  "+score(academic,"gpa"),15,WHITE,true);
        scores.setTextDirection(View.TEXT_DIRECTION_LTR);
        add(progress,scores,10);
        tap(progress,()->section("academic"));
        add(page,progress,3);
        JSONObject state=selected.optJSONObject("session");
        long fetched=java.time.Instant.parse(field(state,"fetchedAt")).toEpochMilli();
        String date=android.text.format.DateFormat.format("HH:mm",new Date(fetched)).toString();
        add(page,button(join("تفاصيل البحث",date,selected.optBoolean("partial")?"البيانات جزئية":""),
            "chevron-left",BG,PURPLE,this::report),4);
        if (field(state,"studentId").isEmpty()) add(page,txt(PortalFlow.MISSING_STUDENT,12,RED,true),4);

        LinearLayout quick=layout(true);
        flex(quick,txt("الخدمات",18,INK,true),0);
        quick.addView(button("الكل","chevron-left",BG,PURPLE,this::services));
        add(page,quick,12);
        LinearLayout shortcuts=layout(true);
        String[] shortcutsKeys={"transcript","activity_grades","attendance","current_courses"};
        String[] labels={"السجل","الدرجات","الغياب","المواد"};
        for (int i=0;i<4;i++) {
            String key=shortcutsKeys[i];
            LinearLayout item=tile(WHITE,18,8);
            item.setGravity(Gravity.CENTER);
            ImageView glyph=pad(icon(group(key).optString(2),ACCENTS[i],40),9,9);
            glyph.setBackground(bg(TONES[i],14));
            item.addView(glyph);
            add(item,centered(labels[i],11,INK),6);
            tap(item,()->section(key));
            flex(shortcuts,item,i==0?0:7);
        }
        add(page,shortcuts,6);
        LinearLayout schedule=layout(true);
        flex(schedule,txt("الجدول الدراسي",18,INK,true),0);
        schedule.addView(button("عرض الكل","chevron-left",BG,PURPLE,()->section("schedule")));
        add(page,schedule,18);
        JSONObject timetable=result("schedule");
        JSONArray slots=timetable.optJSONArray("data");
        if (slots==null || slots.length()==0) add(page,centered(present(timetable.opt("data"))?"اضغط عرض الكل لفتح الجدول":field(timetable,"message"),13,MUTED),14);
        else for (int i=0;i<Math.min(3,slots.length());i++) {
            JSONObject row=slots.optJSONObject(i);
            if (row==null) continue;
            LinearLayout item=tile(TONES[i],20,16);
            add(item,txt(join(pretty("day",field(row,"day","WeekDay")),pretty("time",field(row,"start_time","StartTime")),
                pretty("time",field(row,"end_time","EndTime"))),13,ACCENTS[i],true),0);
            add(item,txt(field(row,"course_name","CourseNameEN","CourseName","CourseCode","course_code"),15,INK,true),6);
            add(item,txt(join(field(row,"room","RoomName"),field(row,"instructor","InstructorName")),12,MUTED,false),4);
            tap(item,()->section("schedule"));
            add(page,item,9);
        }
        nav();
    }

    private void services() {
        tab="services";
        screen();
        top("الخدمات",this::overview);
        add(page,txt(field(selected,"name"),14,MUTED,true),10);
        LinearLayout row=layout(true);
        for (int i=0;i<records.groups.length();i++) {
            JSONArray g=records.groups.optJSONArray(i);
            String key=g.optString(0);
            if (i%2==0) { row=layout(true); add(page,row,12); }
            LinearLayout item=tile(WHITE,19,14);
            ImageView glyph=pad(icon(g.optString(2),ACCENTS[i%5],42),10,10);
            glyph.setBackground(bg(TONES[i%5],15));
            item.addView(glyph);
            add(item,txt(g.optString(1),14,INK,true),10);
            String state=field(result(key),"status");
            add(item,txt(stateLabel(state),11,state.equals("success")?PURPLE:MUTED,true),5);
            tap(item,()->section(key));
            flex(row,item,i%2==0?0:10);
        }
        nav();
    }

    private void fields(LinearLayout box,Object data) {
        if (data instanceof JSONArray) {
            JSONArray rows=(JSONArray)data;
            for (int i=0;i<rows.length();i++) {
                if (!present(rows.opt(i))) continue;
                if (i>0) {
                    View rule=new View(this);
                    rule.setBackgroundColor(BG);
                    box.addView(rule,FILL,dp(2));
                }
                fields(box,rows.opt(i));
            }
        } else if (data instanceof JSONObject) {
            JSONObject item=(JSONObject)data;
            for (String key:keys(item)) {
                Object v=item.opt(key);
                if (!present(v)) continue;
                String title=records.labels.optString(key,key.replace('_',' '));
                if (v instanceof JSONObject || v instanceof JSONArray) {
                    add(box,txt(title,14,PURPLE,true),9);
                    fields(box,v);
                } else {
                    LinearLayout row=pad(layout(true),0,7);
                    flex(row,txt(title,12,MUTED,false),0);
                    TextView detail=txt(pretty(key,v),13,INK,true);
                    detail.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                    flex(row,detail,8);
                    add(box,row,0);
                }
            }
        } else add(box,txt(text(data),13,INK,true),5);
    }

    private void section(String key) {
        if (tab.equals("services") || tab.equals("home")) previous=tab;
        tab=key;
        screen();
        top(group(key).optString(1),this::onBackPressed);
        add(page,txt(field(selected,"name"),13,MUTED,true),10);
        JSONObject section=result(key);
        Object value=section.opt("data");
        if (present(section.opt("message"))) {
            LinearLayout note=tile(WHITE,18,17);
            add(note,txt(stateLabel(field(section,"status")),14,PURPLE,true),0);
            add(note,txt(field(section,"message"),13,MUTED,false),5);
            add(page,note,14);
        }
        if (present(value)) {
            JSONArray items=value instanceof JSONArray?(JSONArray)value:new JSONArray().put(value);
            renderBatch(items,0);
        }
        nav();
    }

    private void renderBatch(JSONArray items,int start) {
        int stop=Math.min(items.length(),start+25);
        for (int i=start;i<stop;i++) {
            Object value=items.opt(i);
            if (!present(value)) continue;
            LinearLayout box=tile(WHITE,19,15);
            if (value instanceof JSONObject) {
                String title=field((JSONObject)value,"course_name","CourseNameEN","CourseName","CourseNameAr");
                if (!title.isEmpty()) add(box,txt(title,15,PURPLE,true),0);
            }
            fields(box,value);
            add(page,box,12);
        }
        if (stop<items.length()) add(page,button("عرض المزيد",null,TONES[0],PURPLE,()->{
            page.removeViewAt(page.getChildCount()-1);
            renderBatch(items,stop);
        }),12);
    }

    @Override public void onBackPressed() {
        if (selected==null) finish();
        else if (tab.equals("home")) leave();
        else if (!tab.equals("services") && previous.equals("services")) services();
        else overview();
    }

    @Override protected void onDestroy() {
        timer.removeCallbacks(expiryCheck);
        if (pinPad!=null) pinPad.dispose();
        task++;
        api.cancel();
        worker.shutdownNow();
        if (progress!=null) progress.dismiss();
        super.onDestroy();
    }
}
