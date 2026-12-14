package eg.suplus.admin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;
import static eg.suplus.admin.RecordsTest.*;

/** Diskless transport checks. No credentials, outbound traffic, or packaged student data. */
public final class PortalFlowTest {
    private static final String START="https://example.invalid/read";
    private static Records records;
    private static final String mail=address(),student=id(),course=id();
    private static final long FUTURE=Long.MAX_VALUE;
    private static final class Local implements PortalFlow.Client {
        List<String> calls=new ArrayList<>();
        Map<String,PortalFlow.Reply> testCases=new HashMap<>();
        boolean cancel;
        void reply(String key,int code,Object body) {
            testCases.put(key,new PortalFlow.Reply(code,String.valueOf(body)));
        }
        @Override public boolean cancelled() {return cancel;}
        @Override public PortalFlow.Reply send(String key,String q,String sid,String cid) throws IOException {
            calls.add(key);
            if (key.equals("lookup")) check(q.equals(mail) && sid.isEmpty() && cid.isEmpty());
            else {
                check(q.isEmpty() && student.equals(sid));
                check(ReadPlan.perCourse(key)?cid.equals(course):cid.isEmpty());
            }
            if (key.equals("warnings") && !testCases.containsKey(key)) throw new IOException();
            return testCases.getOrDefault(key,new PortalFlow.Reply(204,""));
        }
    }

    private static JSONObject root() throws Exception {
        return new JSONObject().put("StudentID",student).put("Email",mail).put("FullName",id())
            .put("StudentCode",id()).put("GPA",0);
    }
    private static ReadPlan mapped() throws Exception {
        JSONObject routes=new JSONObject();
        for (String key:ReadPlan.ORDER) routes.put(key,new JSONObject().put("enabled",true)
            .put("readOnly",true).put("scope","read").put("documentation",id()).put("path","/"+key)
            .put("method","GET").put("studentParam","sid").put("courseParam","cid"));
        return new ReadPlan(new JSONObject().put("lookupUrl",START).put("reads",routes).toString());
    }

    private static JSONObject run(Local client, ReadPlan plan,long expiry) throws Exception {
        return new PortalFlow(records,plan,new PortalFlow.Session(START,id(),expiry),client,key->{})
            .run(" "+mail.toUpperCase(Locale.ROOT)+" ");
    }
    private static void expired(Local client,long expiry) throws Exception {
        try { run(client,mapped(),expiry); throw new AssertionError("expired session accepted"); }
        catch (PortalFlow.Expired e) {check(PortalFlow.EXPIRED.equals(e.getMessage()));}
    }
    private static void fail(int code,String body,String cause) throws Exception {
        Local c=new Local();
        c.reply("lookup",code,body);
        try {run(c,mapped(),FUTURE);throw new AssertionError("bad lookup accepted");}
        catch (IllegalArgumentException e) {check(e.getMessage().contains(cause));}
        check(c.calls.equals(List.of("lookup")));
    }

    public static void main(String[] args) throws Exception {
        records=new Records(Files.readString(Path.of("android/app/src/main/assets/catalog.json")));
        for (String invalid:new String[]{"","user@su.edu.eg.example","x@y.su.edu.eg","x..x@su.edu.eg",
                "x.@su.edu.eg","x y@su.edu.eg","<x>@su.edu.eg","user@su.edu.eg\nbad","a".repeat(65)+"@su.edu.eg"})
            reject(()->Records.email(invalid));
        Local c=new Local();
        ReadPlan none=new ReadPlan(Files.readString(Path.of("android/app/src/main/assets/portal-reads.json")));
        check(none.count(START)==0);
        ReadPlan plan=mapped();
        check(plan.count(START)==11 && plan.count(START+"x")==0);
        check(plan.target(START,"final_grades",student,course).getQuery().equals("sid="+student+"&cid="+course));
        try {plan.target(START,"profile","","");throw new AssertionError();}
        catch (IllegalArgumentException expected) {check(true);}
        for (String envelope:List.of("data","result","items","rows","payload","json")) {
            c=new Local();
            c.reply("lookup",200,new JSONObject().put(envelope,new JSONArray().put(root())));
            JSONObject single=run(c,none,FUTURE);
            check(c.calls.equals(List.of("lookup")));
            check(single.getJSONObject("session").getString("studentId").equals(student));
            check(single.getJSONObject("normalized").getJSONObject("personal").getString("status").equals("disabled"));
        }
        Local noId=new Local();
        JSONObject partial=root();
        partial.remove("StudentID");
        noId.reply("lookup",200,partial);
        JSONObject missing=run(noId,plan,FUTURE);
        check(noId.calls.size()==1);
        check(missing.getJSONObject("normalized").getJSONObject("schedule").getString("status").equals("missing_id"));

        c=new Local();
        String secret=id();
        c.reply("lookup",200,new JSONObject().put("result",new JSONObject().put("payload",new JSONObject()
            .put("rows",new JSONArray().put(root().put("Authorization",secret))))));
        c.reply("profile",200,new JSONObject().put("name_en",id()).put("StudentID",student));
        c.reply("personal",403,secret);
        JSONObject one=new JSONObject().put("CourseID",course);
        c.reply("current_courses",200,new JSONObject().put("items",new JSONArray().put(one).put(one)
            .put(new JSONObject().put("CourseCode",id()))));
        c.reply("schedule",404,secret);
        c.reply("attendance",500,secret);
        c.reply("activity_grades",200,new JSONObject().put("CourseID",course).put("Midterm",0));
        c.reply("final_grades",200,new JSONObject().put("CourseID",id()).put("FinalGrade",id()));
        c.reply("transcript",200,"<html>");
        c.reply("earned_hours",200,new JSONObject().put("data",0));
        c.reply("remaining_courses",200,new JSONObject().put("data",new JSONArray()));
        JSONObject out=run(c,plan,FUTURE);
        check(c.calls.get(0).equals("lookup"));
        check(c.calls.subList(1,c.calls.size()).equals(Arrays.asList(ReadPlan.ORDER)));
        check(!out.toString().contains(secret) && !out.getJSONArray("requests").toString().contains(mail));
        check(out.getJSONObject("sections").getJSONObject("academic").getInt("completed_hours")==0);
        String[] expected={"success","forbidden","success","not_found","portal_error","network_error",
            "partial","parse_error","parse_error","success","empty"};
        for (int i=0;i<expected.length;i++) {
            JSONObject item=out.getJSONObject("normalized").getJSONObject(ReadPlan.ORDER[i]);
            check(expected[i].equals(item.getString("status")));
            check(item.has("data") && item.has("source") && item.has("fetchedAt"));
        }
        Local expired=new Local();
        expired(expired,0);
        check(expired.calls.isEmpty());
        expired.reply("lookup",200,root());
        expired.reply("profile",401,"");
        expired(expired,FUTURE);
        check(expired.calls.equals(List.of("lookup","profile")));
        Local cancel=new Local();
        cancel.cancel=true;
        try {run(cancel,plan,FUTURE); throw new AssertionError();}
        catch (java.util.concurrent.CancellationException expectedCancel) {check(cancel.calls.isEmpty());}
        fail(403,"","صلاحية");
        fail(404,"","المسار");
        fail(500,"","خطأ");
        fail(200,"","سجلًا");
        fail(200,"unknown","تنسيق");
        fail(200,root().put("Email",address()).toString(),"تطابق");
        fail(200,root().put("profile",new JSONObject().put("StudentID",id())).toString(),"تطابق");
        System.out.println(checks+" authorized-flow checks passed");
    }
}
