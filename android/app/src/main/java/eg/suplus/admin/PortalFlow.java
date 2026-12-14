package eg.suplus.admin;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import org.json.JSONArray;
import org.json.JSONObject;
import static eg.suplus.admin.Records.*;

/** One authenticated search. All calls are serial, on the worker thread. */
final class PortalFlow {
    static final String EXPIRED="Session expired — please authenticate again.";
    static final String DISABLED="طلب القسم غير مفعّل. يلزم توثيق وصلاحية قراءة.";
    static final String MISSING_STUDENT="لم يرجع البحث StudentID. لم تُرسل طلبات إضافية.";
    static final String MISSING_COURSE="لم يرجع المقرر CourseID. تم تخطي طلبه.";
    static final String EMPTY="رجعت البوابة بدون بيانات لهذا القسم.";
    static final class Expired extends Exception {
        Expired() { super(EXPIRED); }
    }
    interface Client {
        Reply send(String section,String email,String student,String course) throws IOException, Expired;
        boolean cancelled();
    }
    interface Progress { void step(String section); }
    static final class Reply {
        final int code;
        final String body;
        Reply(int code,String body) { this.code=code; this.body=body; }
    }
    static final class Session {
        final String lookup,ref;
        final long expiresAt;
        Session(String lookup,String ref,long expiresAt) {
            BrowserLogin.https(lookup);
            if (ref==null || ref.isEmpty()) throw new IllegalArgumentException("سجّل الدخول بحساب الإدارة.");
            this.lookup=lookup;
            this.ref=ref;
            this.expiresAt=expiresAt;
        }
    }

    private static final class Response {
        final String section;
        final String time=Instant.now().toString();
        int code;
        String body,status="success",message="";
        Object data;
        Response(String section) { this.section=section; }
        void fail(String state,String why) { status=state; message=why; data=null; }
        JSONObject summary() throws Exception {
            return new JSONObject().put("section",section).put("status",status).put("httpCode",code)
                .put("message",message).put("source","official portal").put("fetchedAt",time);
        }
    }
    private final Records records;
    private final ReadPlan plan;
    private final Client client;
    private final Progress progress;
    private final Session session;
    private final List<Response> responses=new ArrayList<>();
    private final JSONObject results=new JSONObject();
    private String student="",address="";
    private int chars;
    private JSONObject data;

    PortalFlow(Records records,ReadPlan plan,Session session,Client client,Progress progress) {
        this.records=records; this.plan=plan; this.session=session; this.client=client; this.progress=progress;
    }

    private void checkSession() throws Expired {
        if (client.cancelled() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (session.expiresAt<=System.currentTimeMillis()) throw new Expired();
    }

    private Response request(String section,String course) throws Exception {
        checkSession();
        progress.step(section);
        Response entry=new Response(section);
        responses.add(entry);
        boolean lookup=section.equals("lookup");
        try {
            Reply reply=client.send(section,lookup?address:"",student,course);
            entry.code=reply.code;
            entry.body=reply.body==null?"":reply.body;
        } catch (IOException e) {
            checkSession();
            entry.fail("network_error","تعذّر الاتصال بالبوابة أو قراءة الاستجابة.");
            return entry;
        }
        checkSession();
        if (entry.code==401) {
            entry.fail("expired",EXPIRED);
            throw new Expired();
        }
        chars+=entry.body.length();
        if (chars>8388608) throw new IllegalArgumentException("حجم نتائج البحث أكبر من المسموح.");
        if (entry.code==403) entry.fail("forbidden","ليس للحساب صلاحية قراءة هذه البيانات.");
        else if (entry.code==404) entry.fail("not_found","لم يُعثر على المسار أو السجل. راجع الرابط والمعرّف.");
        else if (entry.code>=500) entry.fail("portal_error","حدث خطأ في بوابة الجامعة. حاول لاحقًا.");
        else if (entry.code<200 || entry.code>=300) entry.fail("http_error","رفضت البوابة الطلب.");
        else if (entry.code==204 || entry.body.trim().isEmpty()) entry.fail("empty",EMPTY);
        else try {
            Object parsed=PortalData.parse(entry.body,section,student,course);
            if (parsed==null) entry.fail("empty",EMPTY);
            else if (lookup) entry.data=PortalData.lookup(records,parsed,address);
            else {
                PortalData.verifyIds(parsed,student,course);
                entry.data=normalize(section,parsed);
            }
        } catch (PortalData.Invalid e) {
            entry.fail("parse_error",e.getMessage());
        } catch (org.json.JSONException | IllegalArgumentException | StackOverflowError e) {
            entry.fail("parse_error",PortalData.FORMAT);
        }
        return entry;
    }

    private Object normalize(String key,Object parsed) throws Exception {
        if ("earned_hours".equals(key)) {
            JSONObject item=parsed instanceof JSONObject?(JSONObject)parsed:new JSONObject().put("completed_hours",parsed);
            PortalData.canonical(item);
            if (!field(item,"completed_hours").matches("[0-9]+(\\.[0-9]+)?")) throw new PortalData.Invalid(PortalData.FORMAT);
            return item;
        }
        List<JSONObject> rows=PortalData.rows(parsed);
        if (key.equals("profile") || key.equals("personal")) {
            if (rows.size()!=1) throw new PortalData.Invalid(PortalData.FORMAT);
            JSONObject item=rows.get(0);
            PortalData.canonical(item);
            JSONObject original=data.getJSONObject("profile");
            String code=field(item,"student_code");
            if ((!field(item,"email").isEmpty() && !address.equals(field(item,"email"))) ||
                (!code.isEmpty() && !field(original,"student_code").isEmpty() && !code.equals(field(original,"student_code"))))
                throw new PortalData.Invalid(PortalData.MISMATCH);
            if (key.equals("profile")) {
                if (field(item,"student_id","name_ar","name_en","student_code","department","level","email").isEmpty())
                    throw new PortalData.Invalid(PortalData.FORMAT);
                for (String k:keys(original)) if (!present(item.opt(k))) item.put(k,original.opt(k));
            }
            return item;
        }
        for (JSONObject row:rows) {
            boolean scalar=false;
            for (String field:keys(row)) {
                Object value=row.opt(field);
                if (field.equalsIgnoreCase("message") || field.equalsIgnoreCase("status") || field.equalsIgnoreCase("success")) continue;
                if (present(value) && !(value instanceof JSONObject) && !(value instanceof JSONArray)) scalar=true;
            }
            if (!scalar) throw new PortalData.Invalid(PortalData.FORMAT);
        }
        if (key.equals("schedule")) rows.sort((a,b)->Integer.compare(slot(a),slot(b)));
        return new JSONArray(rows);
    }

    private JSONObject normalized(String key,String status,Object value,String reason,String time) throws Exception {
        return new JSONObject().put("section",key).put("status",status)
            .put("data",value==null?new JSONArray():value).put("message",reason)
            .put("source","official portal").put("fetchedAt",time);
    }

    private void set(String key,String status,Object value,String message) throws Exception {
        if (value==null) data.remove(key); else data.put(key,value);
        results.put(key,normalized(key,status,value,message,Instant.now().toString()));
    }

    private void skip(String key,String state,String reason) throws Exception {
        if (!present(data.opt(key))) set(key,state,null,reason);
    }

    private void grades(String key) throws Exception {
        Object registered=data.opt("current_courses");
        if (!present(registered)) {
            skip(key,"skipped","لا توجد قائمة مقررات مؤكدة لتحديد CourseID.");
            return;
        }
        Map<String,JSONObject> courses=new LinkedHashMap<>();
        int missing=0;
        List<JSONObject> rows;
        try { rows=PortalData.rows(registered); }
        catch (PortalData.Invalid invalid) { skip(key,"parse_error",invalid.getMessage()); return; }
        for (JSONObject course:rows) {
            String id;
            try {
                PortalData.verifyIds(course,student,"");
                id=PortalData.courseId(course);
            } catch (PortalData.Invalid invalid) { id=""; }
            if (id.isEmpty()) missing++;
            else courses.putIfAbsent(id,course);
        }
        if (courses.size()>100) {
            skip(key,"skipped","قائمة المقررات أكبر من حد البحث. راجع المصدر.");
            return;
        }
        JSONArray collected=new JSONArray();
        String reason=missing==0?"":MISSING_COURSE+" ("+missing+")";
        String status=missing==0?"empty":"missing_id";
        for (Map.Entry<String,JSONObject> course:courses.entrySet()) {
            Response response=request(key,course.getKey());
            if ("forbidden".equals(response.status)) {
                set(key,response.status,null,response.message);
                return;
            }
            if (response.data!=null) {
                JSONObject item=new JSONObject().put("course_id",course.getKey()).put("assessments",response.data);
                String name=field(course.getValue(),"course_name","CourseName","CourseNameEN","CourseCode","course_code");
                if (!name.isEmpty()) item.put("course_name",name);
                collected.put(item);
            } else if (!"empty".equals(response.status)) {
                status=response.status;
                if (!reason.contains(response.message)) reason=(reason+" "+response.message).trim();
            }
        }
        if (collected.length()>0) set(key,reason.isEmpty()?"success":"partial",collected,reason);
        else set(key,status,null,reason.isEmpty()?EMPTY:reason);
    }

    JSONObject run(String requested) throws Exception {
        address=email(requested);
        try {
            Response lookup=request("lookup","");
            if (lookup.data==null) {
                String msg="empty".equals(lookup.status)?"البحث لم يُرجع سجلًا لهذا البريد.":lookup.message;
                throw new IllegalArgumentException(msg+(lookup.code==0?"":" (HTTP "+lookup.code+")"));
            }
            JSONObject record=(JSONObject)lookup.data;
            data=record.getJSONObject("sections");
            student=PortalData.studentId(data.optJSONObject("profile"));
            try { PortalData.verifyIds(data,student,""); }
            catch (PortalData.Invalid invalid) { throw new IllegalArgumentException(invalid.getMessage()); }
            JSONObject academic=data.getJSONObject("academic");
            if (present(academic.opt("completed_hours")) && !present(data.opt("earned_hours")))
                data.put("earned_hours",new JSONObject().put("completed_hours",academic.opt("completed_hours")));
            for (String key:ReadPlan.ORDER) {
                if (!plan.enabled(session.lookup,key)) { skip(key,"disabled",DISABLED); continue; }
                if (student.isEmpty()) { skip(key,"missing_id",MISSING_STUDENT); continue; }
                if (ReadPlan.perCourse(key)) { grades(key); continue; }
                Response response=request(key,"");
                if (key.equals("profile") && response.data==null) {
                    set(key,"partial",data.opt(key),response.message);
                    continue;
                }
                set(key,response.status,response.data,response.message);
                if (key.equals("earned_hours") && response.data==null) academic.remove("completed_hours");
                if (response.data instanceof JSONObject) {
                    JSONObject obj=(JSONObject)response.data;
                    for (String k:new String[]{"gpa","cgpa","completed_hours","remaining_hours"})
                        if (present(obj.opt(k))) academic.put(k,obj.opt(k));
                }
            }
            checkSession();
            String name=field(data.optJSONObject("profile"),"name_ar","name_en");
            if (!name.isEmpty()) record.put("name",name);
            JSONArray audit=new JSONArray();
            for (Response response:responses) audit.put(response.summary());
            boolean partial=record.optBoolean("partial") || student.isEmpty();
            for (int i=0;i<records.groups.length();i++) {
                String key=records.groups.getJSONArray(i).getString(0);
                if (!results.has(key)) {
                    boolean found=present(data.opt(key));
                    results.put(key,normalized(key,found?"success":"unavailable",data.opt(key),
                        found?"":"القسم غير مرفق في رد البوابة.",lookup.time));
                }
                String status=results.getJSONObject(key).getString("status");
                if (!status.equals("success") && !status.equals("empty") && !status.equals("disabled")
                        && !status.equals("unavailable")) partial=true;
            }
            return record.put("partial",partial).put("normalized",results).put("requests",audit)
                .put("session",new JSONObject().put("ref",session.ref).put("email",address)
                    .put("studentId",student).put("fetchedAt",Instant.now().toString())
                    .put("expiresAt",session.expiresAt));
        } finally {
            // Raw response bodies are needed only during this one aggregation.
            for (Response response:responses) { response.body=null; response.data=null; }
            responses.clear();
        }
    }
}
