package eg.suplus.admin;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

/** Compiled-in read mappings. Neither search results nor user input can add routes. */
final class ReadPlan {
    static final String[] ORDER={"profile","personal","current_courses","schedule","attendance","warnings",
        "activity_grades","final_grades","transcript","earned_hours","remaining_courses"};
    private final Map<String,Route> routes=new HashMap<>();
    final String lookupUrl;
    final JSONObject signIn;

    static boolean perCourse(String key) {
        return "activity_grades".equals(key) || "final_grades".equals(key);
    }

    private static final class Route {
        final String path,student,course;
        Route(String path,String student,String course) {
            this.path=path; this.student=student; this.course=course;
        }
    }

    ReadPlan(String config) throws Exception {
        JSONObject settings=new JSONObject(config);
        lookupUrl=settings.optString("lookupUrl","").trim();
        JSONObject provider=settings.optJSONObject("signIn");
        if (!settings.isNull("signIn") && provider==null)
            throw new IllegalArgumentException("إعدادات دخول الإدارة غير صالحة.");
        signIn=provider==null?null:BrowserLogin.fromProfile(provider.put("url",lookupUrl),"",0).profile();
        if (lookupUrl.isEmpty()) return;
        BrowserLogin.https(lookupUrl);
        JSONObject approved=settings.getJSONObject("reads");
        for (String key:ORDER) {
            JSONObject rule=approved.optJSONObject(key);
            if (rule==null || !Boolean.TRUE.equals(rule.opt("enabled")) ||
                !"GET".equals(rule.optString("method")) || !Boolean.TRUE.equals(rule.opt("readOnly")) ||
                Records.field(rule,"documentation").isEmpty() || Records.field(rule,"scope").isEmpty()) continue;
            String path=rule.optString("path"), student=rule.optString("studentParam"), course=rule.optString("courseParam");
            if (!path.matches("/[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*") || !student.matches("[A-Za-z][A-Za-z0-9_]{0,63}")) continue;
            if (perCourse(key) && (!course.matches("[A-Za-z][A-Za-z0-9_]{0,63}") || course.equalsIgnoreCase(student))) continue;
            routes.put(key,new Route(path,student,course));
        }
    }

    boolean enabled(String lookup,String section) { return lookupUrl.equals(lookup) && routes.containsKey(section); }
    int count(String lookup) { return lookupUrl.equals(lookup)?routes.size():0; }

    URI target(String lookup,String section,String studentId,String courseId) throws Exception {
        if (!enabled(lookup,section)) throw new IllegalStateException("الطلب غير مفعّل.");
        Route route=routes.get(section);
        if (studentId.isEmpty() || (perCourse(section) && courseId.isEmpty()))
            throw new IllegalArgumentException("معرّف ناقص.");
        String query=route.student+"="+java.net.URLEncoder.encode(studentId,"UTF-8");
        if (perCourse(section)) query+="&"+route.course+"="+java.net.URLEncoder.encode(courseId,"UTF-8");
        URI origin=BrowserLogin.https(lookupUrl);
        return new URI("https",null,origin.getHost(),origin.getPort(),route.path,null,null).resolve(route.path+"?"+query);
    }
}
