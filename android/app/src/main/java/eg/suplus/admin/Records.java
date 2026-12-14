package eg.suplus.admin;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Normalizes a single authorized response in the V18 or SU+ V15 format. */
final class Records {
    final JSONArray groups;
    final JSONObject labels, translations, guide;
    private static final Pattern PRIVATE = Pattern.compile(
        "pass(word|wd)?$|secret|token|cookie|authorization|webhook|api[_-]?key|session|credential|^headers$|^jwt$", Pattern.CASE_INSENSITIVE);
    private static final String WRONG = "البريد في الملف لا يطابق الطالب المطلوب.";

    Records(String catalog) throws Exception {
        JSONObject meta = new JSONObject(catalog);
        groups = meta.getJSONArray("groups");
        labels = meta.getJSONObject("labels");
        translations = meta.getJSONObject("translations");
        guide = meta.getJSONObject("guide");
    }

    static String text(Object v) {
        return v == null || v == JSONObject.NULL ? "" : v.toString().trim();
    }

    static String field(JSONObject obj, String... keys) {
        if (obj != null) for (String k : keys) {
            Object v = obj.opt(k);
            if (!(v instanceof JSONObject || v instanceof JSONArray) && !text(v).isEmpty()) return text(v);
        }
        return "";
    }

    static String email(String raw) {
        String address = raw==null?"":raw.trim().toLowerCase(Locale.ROOT);
        if (address.indexOf('@')>64 || !address.matches("[a-z0-9][a-z0-9_%+\\-]*(?:\\.[a-z0-9_%+\\-]+)*@su\\.edu\\.eg"))
            throw new IllegalArgumentException("اكتب بريدًا جامعيًا صحيحًا ينتهي بـ ‎@su.edu.eg");
        return address;
    }

    static List<String> keys(JSONObject obj) {
        List<String> keys = new ArrayList<>();
        if (obj != null) for (Iterator<String> i = obj.keys(); i.hasNext();) keys.add(i.next());
        return keys;
    }

    static boolean present(Object v) {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject)v;
            for (String key : keys(o)) if (present(o.opt(key))) return true;
            return false;
        }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray)v;
            for (int i = 0; i < a.length(); i++) if (present(a.opt(i))) return true;
            return false;
        }
        return !text(v).isEmpty();
    }

    static void clean(Object value, int depth) {
        if (depth > 15) throw new IllegalArgumentException("تفاصيل السجل متداخلة أكثر من اللازم.");
        if (value instanceof JSONObject) {
            JSONObject obj = (JSONObject)value;
            for (String k : keys(obj)) {
                if (PRIVATE.matcher(k).find()) obj.remove(k);
                else clean(obj.opt(k), depth+1);
            }
        } else if (value instanceof JSONArray) {
            JSONArray a = (JSONArray)value;
            for (int i = 0; i < a.length(); i++) clean(a.opt(i), depth+1);
        }
    }

    static Object decode(Object raw) throws Exception {
        if (!(raw instanceof String)) return raw;
        String value = ((String)raw).trim();
        if (!value.startsWith("{") && !value.startsWith("[")) return value;
        JSONTokener tokenizer = new JSONTokener(value);
        Object result = tokenizer.nextValue();
        if (tokenizer.nextClean() != 0) throw new IllegalArgumentException("صيغة البيانات غير صالحة.");
        return result;
    }

    private static JSONObject object(Object value) {
        return value instanceof JSONObject ? (JSONObject)value : new JSONObject();
    }

    private static long date(String value) {
        try { return OffsetDateTime.parse(value).toInstant().toEpochMilli(); }
        catch (Exception e) { return 0; }
    }

    private static void flatten(Object v, List<JSONObject> rows) {
        if (v instanceof JSONObject) {
            JSONObject row = (JSONObject)v;
            rows.add(row);
            for (String key : keys(row)) flatten(row.opt(key), rows);
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray)v;
            for (int i = 0; i < a.length(); i++) flatten(a.opt(i), rows);
        }
    }

    private static List<JSONObject> rows(Object value) {
        List<JSONObject> out = new ArrayList<>();
        flatten(value, out);
        return out;
    }

    private static Object part(JSONObject cache, String key) {
        return object(cache.opt(key)).opt("data");
    }

    private JSONObject fromCache(JSONObject input, JSONObject cache) throws Exception {
        JSONObject result = new JSONObject();
        for (String key : new String[]{"email","portal_email","name_ar","name_en"}) result.put(key, input.opt(key));
        JSONObject sections = new JSONObject();
        JSONObject profile = new JSONObject();
        for (JSONObject row : rows(part(cache, "SEC_PROFILE"))) {
            if (row.has("StudentCode") || row.has("FirstNameEN")) profile = row;
            if (row.has("FirstNameEN")) break;
        }
        String name = "";
        for (String key : new String[]{"FirstNameEN","SecondNameEN","ThirdNameEN","LastNameEN"})
            name = (name + " " + field(profile,key)).trim();
        if (field(result,"name_en").isEmpty()) result.put("name_en",name);
        result.put("student_code",field(profile,"StudentCode","Student_Code","StudentNo","UniversityCode"));
        result.put("department",field(profile,"FacultyName_EN","DepartmentName_EN"));
        result.put("level",field(profile,"Level","LevelName"));
        sections.put("profile", profile);
        String[] mapping = {"personal","SEC_PERSONAL","current_courses","SEC_CURRENT","schedule","SEC_SCHEDULE",
            "attendance","SEC_ATTENDANCE","warnings","SEC_WARNINGS","absence_details","SEC_ABSENCE",
            "advising","SEC_ADVISING","registration","SEC_REGISTRATION","academic_years","SEC_YEARS","military","SEC_MILITARY"};
        for (int i=0; i<mapping.length; i+=2) sections.put(mapping[i],part(cache,mapping[i+1]));
        JSONArray slots = new JSONArray();
        for (JSONObject row : rows(part(cache, "SEC_TIMETABLE")))
            if (row.has("CourseCode") && (row.has("StartTime") || row.has("WeekDay"))) slots.put(row);
        if (slots.length() > 0) sections.put("schedule",slots);
        Object history = part(cache,"SEC_HISTORY");
        sections.put("transcript",present(history) ? history : part(cache,"SEC_TRANSCRIPT"));
        JSONArray summaries = new JSONArray();
        for (JSONObject term : rows(history)) if (term.optJSONObject("Summary") != null) summaries.put(term.opt("Summary"));
        Object current = part(cache,"SEC_SUMMARY");
        sections.put("summaries",summaries.length() > 0 ? summaries : current);
        List<JSONObject> candidates = rows(current);
        candidates.addAll(rows(summaries));
        JSONObject latest = new JSONObject();
        for (JSONObject row : candidates) {
            if ((row.has("CGPA") || row.has("CumEarnedCredits") || row.has("GPA"))
                    && row.optLong("Semester_year",0) >= latest.optLong("Semester_year",0)) latest = row;
        }
        result.put("cgpa",latest.opt("CGPA")).put("gpa",latest.opt("GPA")).put("completed_hours",latest.opt("CumEarnedCredits"));
        long last = 0;
        JSONArray grades = new JSONArray();
        for (String key : keys(cache)) {
            last = Math.max(last,date(field(cache.optJSONObject(key),"at")));
            if (key.startsWith("GRADES:")) grades.put(new JSONObject().put("CourseCode",key.substring(7)).put("assessments",part(cache,key)));
        }
        if (last > 0) result.put("last_sync", Instant.ofEpochMilli(last).toString());
        return result.put("archive_payload",sections.put("activity_grades",grades));
    }

    static int slot(Object value) {
        JSONObject row = object(value);
        String day = field(row,"day","WeekDay").toLowerCase(Locale.ROOT);
        String[] days = {"saturday|sat|السبت","sunday|sun|الأحد|الاحد","monday|mon|الاثنين|الإثنين",
            "tuesday|tue|الثلاثاء","wednesday|wed|الأربعاء|الاربعاء","thursday|thu|الخميس","friday|fri|الجمعة"};
        int index = 0;
        while (index < days.length && !day.matches(days[index])) index++;
        String[] time = field(row,"start_time","StartTime").split(":");
        int minutes = 0;
        if (time.length >= 2 && time[0].matches("\\d{1,2}") && time[1].matches("\\d{2}"))
            minutes = Integer.parseInt(time[0])*60 + Integer.parseInt(time[1]);
        return index*1440 + minutes;
    }

    private static void merge(JSONObject sections, JSONObject row, String section, String fields) throws Exception {
        JSONObject dest = object(sections.opt(section));
        for (String key : fields.split(" ")) if (!present(dest.opt(key)) && present(row.opt(key))) dest.put(key,row.opt(key));
        sections.put(section,dest);
    }

    JSONObject record(JSONObject input, String requested) throws Exception {
        JSONObject row = input.optJSONObject("json") != null ? input.optJSONObject("json") : input;
        if (row.has("nodes") && row.has("connections"))
            throw new IllegalArgumentException("رد السيرفر يحتوي على إعدادات تشغيل بدل سجل الطالب.");
        clean(row,0);
        if (row.optJSONObject("cache") != null) row = fromCache(row,row.getJSONObject("cache"));
        if ("extraction_error".equals(field(row,"data_status"))) throw new IllegalArgumentException("استخراج السجل غير مكتمل.");
        Object payload = decode(row.opt("archive_payload"));
        if (present(payload) && !(payload instanceof JSONObject)) throw new IllegalArgumentException("الأرشيف غير صالح.");
        JSONObject archive = object(payload);
        clean(archive,0);
        JSONObject sections = new JSONObject();
        for (int i=0; i<groups.length(); i++) {
            String key = groups.getJSONArray(i).getString(0);
            Object v = archive.opt(key);
            if (!present(v)) v = decode(row.opt(key));
            clean(v,0);
            if (present(v)) sections.put(key,v);
        }
        JSONObject profile = sections.optJSONObject("profile");
        String address = field(row,"email","portal_email");
        address = email(address.isEmpty() ? field(profile,"email") : address);
        for (String other : new String[]{requested,field(row,"portal_email"),field(profile,"email"),
                field(profile,"UniversityEmail"),field(profile,"StudentEmail"),field(row.optJSONObject("profile"),"email")})
            if (other != null && !other.isEmpty() && !address.equals(email(other))) throw new IllegalArgumentException(WRONG);
        String code = field(row,"student_code");
        String nested = field(profile,"student_code","StudentCode");
        if (!code.isEmpty() && !nested.isEmpty() && !code.equals(nested)) throw new IllegalArgumentException("الرقم الجامعي لا يطابق السجل.");
        merge(sections,row,"profile","name_ar name_en student_code department major level student_id");
        merge(sections,row,"academic","gpa cgpa completed_hours remaining_hours standing semester");
        profile = sections.getJSONObject("profile");
        profile.put("email",address);
        String name = field(profile,"name_ar","name_en");
        if (name.isEmpty() && field(profile,"student_id","StudentID").isEmpty())
            throw new IllegalArgumentException("اسم الطالب ومعرّفه غير موجودين في السجل.");
        JSONArray schedule = sections.optJSONArray("schedule");
        if (schedule != null) {
            List<Object> slots = new ArrayList<>();
            for (int j=0; j<schedule.length(); j++) slots.add(schedule.opt(j));
            Collections.sort(slots, (a,b) -> Integer.compare(slot(a),slot(b)));
            sections.put("schedule",new JSONArray(slots));
        }
        return new JSONObject().put("email",address).put("name",name.isEmpty()?address:name).put("sections",sections)
            .put("updated",date(field(row,"last_sync"))).put("partial","partial".equals(field(row,"data_status")));
    }

    JSONObject lookupResult(String raw, String email) throws Exception {
        Object body = decode(raw);
        if (body instanceof JSONArray && ((JSONArray)body).length() == 1) body = ((JSONArray)body).get(0);
        if (!(body instanceof JSONObject)) throw new IllegalArgumentException("متوقع سجل واحد للطالب.");
        return record((JSONObject)body, email);
    }

}
