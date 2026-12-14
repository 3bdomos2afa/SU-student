package eg.suplus.admin;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import static eg.suplus.admin.Records.*;

/** Only traverse declared envelopes; never guess an ID from an arbitrary child or "id". */
final class PortalData {
    static final class Invalid extends Exception {
        Invalid(String message) { super(message); }
    }
    static final String FORMAT="وصلت بيانات لكن تعذّر التعرّف على تنسيق الرد.";
    static final String MISMATCH="بيانات الرد لا تطابق الطالب أو المقرر المطلوب.";
    private static final String[] ENVELOPES={"data","result","items","rows","payload","json"};
    private static final String[] STUDENT={"StudentID","StudentId","studentId","student_id"};
    private static final String[] COURSE={"CourseID","CourseId","courseId","course_id"};

    private static Object unwrap(Object value,String section,int depth) throws Exception {
        if (depth>12) throw new Invalid(FORMAT);
        if (value==null || value==JSONObject.NULL) return null;
        if (value instanceof String) {
            Object decoded=decode(value);
            if (decoded instanceof String) {
                if (text(value).isEmpty()) return null;
                if (section.equals("earned_hours") && text(value).matches("\\d+(\\.\\d+)?")) return value;
                throw new Invalid(FORMAT);
            }
            return unwrap(decoded,section,depth+1);
        }
        if (value instanceof JSONArray) {
            JSONArray array=(JSONArray)value;
            if (array.length()==0) return null;
            if (array.length()==1) return unwrap(array.get(0),section,depth+1);
            return array;
        }
        if (!(value instanceof JSONObject)) {
            if (section.equals("earned_hours") && value instanceof Number) return value;
            throw new Invalid(FORMAT);
        }
        JSONObject obj=(JSONObject)value;
        if (obj.length()==0) return null;
        if (obj.has("nodes") && obj.has("connections")) throw new Invalid(FORMAT);
        if (!obj.optBoolean("success",true) || (present(obj.opt("error")) && !Boolean.FALSE.equals(obj.opt("error")))) throw new Invalid(FORMAT);
        if ("lookup".equals(section) && (obj.has("profile") || obj.has("archive_payload") || obj.has("cache"))) return obj;
        String wrapper=null;
        for (String key:keys(obj)) for (String candidate:ENVELOPES) {
            if (candidate.equalsIgnoreCase(key)) {
                if (wrapper!=null) throw new Invalid(FORMAT);
                wrapper=key;
            }
        }
        if (wrapper!=null) {
            Object inner=unwrap(obj.opt(wrapper),section,depth+1);
            if ("lookup".equals(section) && inner instanceof JSONObject && (hasMail(obj) || !studentId(obj).isEmpty())) {
                JSONObject child=(JSONObject)inner;
                String parentId=studentId(obj), childId=studentId(child);
                if (!parentId.isEmpty() && !childId.isEmpty() && !parentId.equals(childId)) throw new Invalid(MISMATCH);
                if (childId.isEmpty() && !parentId.isEmpty()) child.put("student_id",parentId);
                for (String key:new String[]{"StudentCode","student_code","StudentName","FullName","name_ar","name_en","GPA","CGPA"})
                    alias(child,key,obj,key);
                if (hasMail(obj)) {
                    String parentMail=mail(obj);
                    if (hasMail(child) && !parentMail.equals(mail(child))) throw new Invalid(MISMATCH);
                    child.put("email",parentMail);
                }
            }
            return inner;
        }
        if (!section.equals("lookup") && obj.has(section)) return unwrap(obj.opt(section),section,depth+1);
        return obj;
    }

    static Object parse(String body,String section,String student,String course) throws Exception {
        if (body==null || body.trim().isEmpty() || "null".equals(body.trim())) return null;
        Object parsed=decode(body);
        clean(parsed,0);
        if (!"lookup".equals(section)) verifyIds(parsed,student,course);
        Object raw=unwrap(parsed,section,0);
        clean(raw,0);
        return raw;
    }

    private static String identifier(JSONObject obj, String[] names) throws Invalid {
        if (obj==null) return "";
        String seen="";
        for (String key:names) {
            Object v=obj.opt(key);
            if (v==null || v==JSONObject.NULL || text(v).isEmpty()) continue;
            String id=text(v);
            if (!(v instanceof String || v instanceof Integer || v instanceof Long) ||
                !id.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,127}") ||
                id.matches("0+") || id.equalsIgnoreCase("null") || id.equalsIgnoreCase("undefined"))
                throw new Invalid("معرّف غير صالح في الرد.");
            if (!seen.isEmpty() && !seen.equals(id)) throw new Invalid(MISMATCH);
            seen=id;
        }
        return seen;
    }
    static String studentId(JSONObject obj) throws Invalid { return identifier(obj,STUDENT); }
    static String courseId(JSONObject obj) throws Invalid { return identifier(obj,COURSE); }

    private static final String[] MAIL={"email","Email","portal_email","UniversityEmail","StudentEmail","universityEmail"};
    private static boolean hasMail(JSONObject obj) { return !field(obj,MAIL).isEmpty(); }
    private static String mail(JSONObject obj) throws Invalid {
        String address="";
        for (String key:MAIL) {
            String v=field(obj,key);
            if (v.isEmpty()) continue;
            String normalized=email(v);
            if (!address.isEmpty() && !address.equals(normalized)) throw new Invalid(MISMATCH);
            address=normalized;
        }
        return address;
    }

    static void alias(JSONObject dst,String key,JSONObject src,String... alternatives) throws Exception {
        if (src==null || present(dst.opt(key))) return;
        for (String alt:alternatives) if (!field(src,alt).isEmpty()) {
            dst.put(key,src.opt(alt));
            return;
        }
    }

    static void canonical(JSONObject row) throws Exception {
        String sid=studentId(row);
        if (!sid.isEmpty()) row.put("student_id",sid);
        if (hasMail(row)) row.put("email",mail(row));
        alias(row,"student_code",row,"StudentCode","studentCode","Student_Code");
        alias(row,"department",row,"Department","DepartmentName_EN","FacultyName_EN");
        alias(row,"level",row,"Level","LevelName");
        alias(row,"major",row,"Major","SpecializationNameEN","ProgramNameEN");
        alias(row,"standing",row,"AcademicStanding","Standing");
        alias(row,"name_ar",row,"StudentNameAR","NameAR","FullNameAR","ArabicName");
        alias(row,"name_en",row,"StudentName","StudentNameEN","FullName","FullNameEN","Name","name","fullName");
        alias(row,"gpa",row,"GPA","SemesterGPA");
        alias(row,"cgpa",row,"CGPA","CumulativeGPA");
        alias(row,"completed_hours",row,"EarnedHours","earned_hours","CumEarnedCredits","EarnedCredits");
        alias(row,"remaining_hours",row,"RemainingHours");
    }

    static JSONObject lookup(Records records,Object raw,String requested) throws Exception {
        if (!(raw instanceof JSONObject)) throw new Invalid("متوقع سجل طالب واحد يطابق البريد.");
        JSONObject row=(JSONObject)raw;
        canonical(row);
        JSONObject archive=null;
        if (row.has("archive_payload")) {
            Object payload=decode(row.opt("archive_payload"));
            if (payload instanceof JSONObject) {
                archive=(JSONObject)payload;
                row.put("archive_payload",archive);
            }
        }
        if (row.has("StudentData") && !row.has("profile")) {
            Object student=unwrap(row.opt("StudentData"),"profile",0);
            if (!(student instanceof JSONObject)) throw new Invalid(FORMAT);
            row.put("profile",student);
        }
        String sid=studentId(row);
        for (JSONObject p:new JSONObject[]{row.optJSONObject("profile"),archive==null?null:archive.optJSONObject("profile")}) {
            if (p==null) continue;
            canonical(p);
            if (hasMail(p) && !requested.equals(mail(p))) throw new Invalid(MISMATCH);
            if (!hasMail(row) && hasMail(p)) row.put("email",mail(p));
            String candidate=studentId(p);
            if (!candidate.isEmpty() && !sid.isEmpty() && !candidate.equals(sid)) throw new Invalid(MISMATCH);
            if (!candidate.isEmpty()) sid=candidate;
            for (String k:new String[]{"gpa","cgpa","completed_hours","remaining_hours"}) alias(row,k,p,k);
        }
        if (!hasMail(row)) throw new Invalid(FORMAT);
        if (!requested.equals(mail(row))) throw new Invalid(MISMATCH);
        if (!sid.isEmpty()) row.put("student_id",sid);
        if (row.optJSONObject("academic")!=null) canonical(row.optJSONObject("academic"));
        if (archive!=null && archive.optJSONObject("academic")!=null) canonical(archive.optJSONObject("academic"));
        JSONObject record=records.record(row,requested);
        JSONObject profile=record.getJSONObject("sections").getJSONObject("profile");
        String nested=studentId(profile);
        if (!nested.isEmpty() && !sid.isEmpty() && !nested.equals(sid)) throw new Invalid(MISMATCH);
        if (sid.isEmpty()) sid=nested;
        if (!sid.isEmpty()) profile.put("student_id",sid);
        return record;
    }

    static List<JSONObject> rows(Object value) throws Invalid {
        List<JSONObject> out=new ArrayList<>();
        if (value instanceof JSONObject) out.add((JSONObject)value);
        else if (value instanceof JSONArray) {
            JSONArray a=(JSONArray)value;
            for (int i=0;i<a.length();i++) {
                if (a.optJSONObject(i)==null) throw new Invalid(FORMAT);
                out.add(a.optJSONObject(i));
            }
        } else if (value!=null) throw new Invalid(FORMAT);
        return out;
    }

    static void verifyIds(Object data,String student,String course) throws Invalid {
        if (data instanceof JSONObject) {
            JSONObject obj=(JSONObject)data;
            String sid=studentId(obj);
            if (!sid.isEmpty() && !student.isEmpty() && !student.equals(sid)) throw new Invalid(MISMATCH);
            if (!course.isEmpty()) {
                String cid=courseId(obj);
                if (!cid.isEmpty() && !course.equals(cid)) throw new Invalid(MISMATCH);
            }
            for (String key:keys(obj)) verifyIds(obj.opt(key),student,course);
        } else if (data instanceof JSONArray) {
            JSONArray a=(JSONArray)data;
            for (int i=0;i<a.length();i++) verifyIds(a.opt(i),student,course);
        }
    }
}
