package eg.suplus.admin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

// Contract checks only. Tests generate opaque identifiers in memory and never modify the app.
public class RecordsTest {
    static String id() { return UUID.randomUUID().toString(); }
    static String address() { return id()+"@example.invalid"; }
    interface Operation { void run() throws Exception; }
    static int checks;

    static void reject(Operation op) throws Exception {
        try { op.run(); }
        catch (IllegalArgumentException | org.json.JSONException expected) { checks++; return; }
        throw new AssertionError("Input should have been rejected");
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError("Failure at check "+(checks+1));
        checks++;
    }

    public static void main(String[] args) throws Exception {
        Records records=new Records(Files.readString(Path.of("android/app/src/main/assets/catalog.json")));
        check(records.groups.length()==22);
        for (String s:new String[]{"","[]","{}","null","email,name_ar","email,email\n,","{\"nodes\":[],\"connections\":{}}"})
            reject(()->records.lookupResult(s,address()));
        if (args.length>0) reject(()->records.lookupResult(Files.readString(Path.of(args[0])),address()));
        String address=address(), name=id(), code=id();
        JSONObject row=new JSONObject().put("email",address).put("name_ar",name).put("student_code",code);
        reject(()->records.lookupResult(row.toString(),address()));
        reject(()->records.lookupResult("[]",address));
        reject(()->records.lookupResult(new JSONArray().put(row).put(row).toString(),address));
        reject(()->records.record(new JSONObject(row.toString()).put("portal_email",address()),address));
        reject(()->records.record(new JSONObject(row.toString()).put("profile",new JSONObject().put("student_code",id())),address));
        reject(()->records.record(new JSONObject(row.toString()).put("data_status","extraction_error"),address));
        JSONObject payload=new JSONObject().put("academic",new JSONObject().put("cgpa",0))
            .put("personal",new JSONObject().put("token",id())).put("registration",new JSONObject().put("period",id()+",\n"+id()));
        row.put("archive_payload",payload.toString()).put("data_status","partial");
        JSONObject result=records.lookupResult(new JSONObject().put("json",row).toString(),address.toUpperCase());
        check(result.getBoolean("partial"));
        check(!result.getJSONObject("sections").has("personal"));
        check(result.getJSONObject("sections").getJSONObject("academic").getDouble("cgpa")==0);
        String first=id();
        JSONObject cache=new JSONObject()
            .put("SEC_PROFILE",entry(new JSONObject().put("StudentData",new JSONArray().put(
                new JSONObject().put("FirstNameEN",name).put("UniversityEmail",address)))))
            .put("SEC_SUMMARY",entry(new JSONObject().put("CGPA",0)))
            .put("SEC_TIMETABLE",entry(new JSONArray().put(new JSONObject().put("CourseCode",id()).put("WeekDay","Sunday"))
                .put(new JSONObject().put("CourseCode",first).put("WeekDay","Saturday"))));
        JSONObject cached=new JSONObject().put("email",address).put("cache",cache);
        JSONObject profile=records.lookupResult(cached.toString(),address);
        check(profile.getString("name").equals(name));
        check(profile.getJSONObject("sections").getJSONObject("academic").getInt("cgpa")==0);
        check(profile.getJSONObject("sections").getJSONArray("schedule").getJSONObject(0).getString("CourseCode").equals(first));
        reject(()->records.record(cached.put("email",address()),null));
        System.out.println(checks+" checks passed");
    }

    static JSONObject entry(Object data) throws Exception {return new JSONObject().put("data",data);}
}
