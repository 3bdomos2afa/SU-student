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
            session.connection(new JSONObject().put("student",new JSONObject()),1);
            throw new AssertionError("A student session cannot authorize this app");
        } catch (IllegalArgumentException expected) { checks++; }
        System.out.println(checks+" browser sign-in checks passed");
    }
}
