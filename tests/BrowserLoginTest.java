package eg.suplus.admin;

import java.net.URI;
import java.net.URLDecoder;
import org.json.JSONObject;

/** Offline protocol checks. No browser, accounts, or live server needed. */
public class BrowserLoginTest {
    private static final String BASE="https://example.invalid";
    private static int checks;

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Sign-in check "+(checks+1)+" failed");
        checks++;
    }

    private static BrowserLogin login() {
        return new BrowserLogin(BASE+"/search",BASE+"/auth",BASE+"/token","client","", "localOnly",0);
    }

    private static String get(String query,String key) throws Exception {
        for (String entry:query.split("&")) {
            String[] pair=entry.split("=",2);
            if (pair[0].equals(key)) return URLDecoder.decode(pair[1],"UTF-8");
        }
        return "";
    }

    public static void main(String[] args) throws Exception {
        // RFC 7636, Appendix B
        check(BrowserLogin.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
            .equals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"));
        for (String u:new String[]{"http://example.invalid","https://other.invalid/","https://x@example.invalid",
                BASE+"?x=y",BASE+"#x",BASE+":8888"}) {
            try {
                new BrowserLogin(BASE+"/search",u,BASE+"/token","client","","",0);
                throw new AssertionError("Incompatible endpoint accepted");
            } catch (IllegalArgumentException expected) { checks++; }
        }
        BrowserLogin session=login();
        URI request=new URI(session.authorize());
        String query=request.getRawQuery();
        String state=get(query,"state");
        check(!query.contains("localOnly") && !query.contains("code_verifier"));
        check(get(query,"redirect_uri").equals(BrowserLogin.REDIRECT));
        check(get(query,"prompt").equals("login"));
        check(get(query,"code_challenge_method").equals("S256"));
        check(state.length()>=43 && !login().authorize().contains(state));
        String callback=BrowserLogin.REDIRECT+"?code=a%2Bb&state="+state;
        check(login().exchangeBody(callback,1)==null);
        check(session.exchangeBody(callback,600001)==null);
        check(session.exchangeBody(callback+"&state="+state,1)==null);
        check(session.exchangeBody(callback+"&access_token=bad",1)==null);
        check(session.exchangeBody(callback.replace("/callback","/wrong"),1)==null);
        check(session.exchangeBody(callback+"#fragment",1)==null);
        String form=session.exchangeBody(callback,1);
        check(get(form,"code").equals("a+b"));
        check(BrowserLogin.challenge(get(form,"code_verifier")).equals(get(query,"code_challenge")));
        check(session.exchangeBody(callback,2)==null);
        check(!session.profile().has("token") && !session.profile().toString().contains("localOnly"));
        try {
            new AdminSession().start(session,new JSONObject().put("student",new JSONObject()),1,1);
            throw new AssertionError("A student session cannot authorize this app");
        } catch (IllegalArgumentException expected) { checks++; }
        checkSession(session);
        checkSettings(session);
        System.out.println(checks+" browser sign-in and session checks passed");
    }

    private static void checkSession(BrowserLogin login) throws Exception {
        String access=java.util.UUID.randomUUID().toString();
        JSONObject reply=new JSONObject().put("access_token",access).put("token_type","bearer");
        AdminSession memory=new AdminSession();
        check(memory.active(1,1)==null);
        memory.start(login,reply,10,3);
        PortalFlow.Session first=memory.active(11,4);
        check(first.lookup.equals(login.searchUrl) && !first.ref.contains(access));
        check(first.expiresAt==10+30*60_000);
        check(memory.authorization(first,11,4).equals("Bearer "+access));
        check(memory.active(11,4)==first);
        check(new AdminSession().active(11,4)==null);
        check(memory.active(first.expiresAt,4)==null);
        check(memory.active(10,3)==null);
        reply.put("expires_in","60");
        memory.start(login,reply,1000,5);
        PortalFlow.Session next=memory.active(1002,7);
        check(!next.ref.equals(first.ref) && next.expiresAt==61000);
        try {
            memory.authorization(first,1002,7);
            throw new AssertionError("Unexpected cross-session access");
        } catch (PortalFlow.Expired expected) { checks++; }
        check(memory.active(60999,60004)==next);
        check(memory.active(1000,60005)==null);
        memory.start(login,reply,10,5);
        next=memory.active(10,5);
        memory.clear();
        check(memory.active(12,7)==null);
        try {
            memory.authorization(next,12,7);
            throw new AssertionError("Used signed-out credentials");
        } catch (PortalFlow.Expired expected) { checks++; }
        for (Object bad:new Object[]{0,-1,1.1,"","nan",Long.MAX_VALUE,JSONObject.NULL}) {
            try {
                memory.start(login,reply.put("expires_in",bad),1000,1000);
                throw new AssertionError("Invalid expiry accepted");
            } catch (IllegalArgumentException expected) { checks++; }
        }
        check(memory.active(12,7)==null);
    }

    private static void checkSettings(BrowserLogin login) throws Exception {
        String secret=java.util.UUID.randomUUID().toString();
        JSONObject old=login.profile().put("token",secret).put("ref",secret).put("expiresAt",123)
            .put("refresh_token",secret).put("password",secret).put("access_token",secret);
        JSONObject safe=BrowserLogin.publicSettings(old);
        check(safe.length()==5 && !safe.toString().contains(secret));
        BrowserLogin resumed=BrowserLogin.fromProfile(safe,login.resumeAddress,10);
        check(resumed.searchUrl.equals(login.searchUrl) && resumed.resumeAddress.equals(login.resumeAddress));
        check(!resumed.authorize().contains(login.resumeAddress));
        JSONObject manual=new JSONObject().put("token",secret).put("url",login.searchUrl);
        JSONObject migrated=BrowserLogin.publicSettings(manual);
        check(migrated.length()==1 && login.searchUrl.equals(migrated.getString("url")));
        check(BrowserLogin.publicSettings(manual.put("url",BASE+"?key="+secret)).length()==0);
        JSONObject config=new JSONObject().put("lookupUrl",login.searchUrl).put("reads",new JSONObject())
            .put("signIn",old);
        ReadPlan plan=new ReadPlan(config.toString());
        check(plan.signIn.length()==5 && !plan.signIn.toString().contains(secret));
        check(plan.count(login.searchUrl)==0);
        try {
            old.put("tokenEndpoint","https://other.invalid/path");
            new ReadPlan(config.toString());
            throw new AssertionError("Unexpected token origin accepted");
        } catch (IllegalArgumentException expected) { checks++; }
        check(new ReadPlan(config.put("signIn",JSONObject.NULL).toString()).signIn==null);
    }
}
