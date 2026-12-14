package eg.suplus.admin;

import org.json.JSONObject;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Authorization code with PKCE for the administration API. No student sessions are accepted. */
final class BrowserLogin {
    static final String REDIRECT = "eg.suplus.admin://oauth/callback";
    static final long TIME_LIMIT = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    final String searchUrl, authorizationUrl, tokenUrl, clientId, scope;
    final String resumeAddress;
    private final String verifier = randomValue();
    private final String state = randomValue();
    private final long started;
    private boolean consumed;

    BrowserLogin(String searchUrl, String authorizationUrl, String tokenUrl,
                 String clientId, String scope, String resumeAddress, long now) {
        URI server = https(searchUrl);
        if (!sameOrigin(server, https(authorizationUrl)) || !sameOrigin(server, https(tokenUrl)))
            throw new IllegalArgumentException("استخدم روابط البحث والتفويض والرمز على نفس خادم الإدارة.");
        if (!clientId.matches("[!-~]{1,512}"))
            throw new IllegalArgumentException("أدخل معرّف تطبيق الإدارة المسجل لدى الخدمة.");
        if (scope.length()>512 || (!scope.isEmpty() && !scope.matches("[\\x21\\x23-\\x5b\\x5d-\\x7e ]+")))
            throw new IllegalArgumentException("راجع نطاق الصلاحيات.");
        this.searchUrl=searchUrl;
        this.authorizationUrl=authorizationUrl;
        this.tokenUrl=tokenUrl;
        this.clientId=clientId;
        this.scope=scope;
        this.resumeAddress=resumeAddress;
        started=now;
    }

    static URI https(String raw) {
        try {
            URI u = new URI(raw);
            if ("https".equalsIgnoreCase(u.getScheme()) && u.getHost()!=null && u.getUserInfo()==null
                    && u.getRawQuery()==null && u.getRawFragment()==null && u.getPort()!=0 && u.getPort()<=65535)
                return u;
        } catch (Exception ignored) { }
        throw new IllegalArgumentException("أدخل روابط HTTPS كاملة بدون بيانات دخول أو معاملات إضافية.");
    }

    private static boolean sameOrigin(URI a,URI b) {
        return a.getHost().equalsIgnoreCase(b.getHost()) &&
            (a.getPort()==-1?443:a.getPort())==(b.getPort()==-1?443:b.getPort());
    }

    private static String randomValue() {
        byte[] bytes=new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String challenge(String value) throws Exception {
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    private static String encode(String text) throws Exception {
        return URLEncoder.encode(text,"UTF-8");
    }

    String authorize() throws Exception {
        return authorizationUrl+"?response_type=code&prompt=login&client_id="+encode(clientId)
            +"&redirect_uri="+encode(REDIRECT)+"&code_challenge_method=S256&code_challenge="+challenge(verifier)
            +"&state="+state+(scope.isEmpty()?"":"&scope="+encode(scope));
    }

    boolean expired(long now) {
        return now<started || now-started>TIME_LIMIT;
    }

    // Untrusted deep links never determine the API destination or supply an access token.
    synchronized String exchangeBody(String callback,long now) {
        if (consumed || expired(now) || callback==null || callback.length()>12288
                || !callback.startsWith(REDIRECT+"?") || callback.indexOf('#')>=0) return null;
        Map<String,String> params=new HashMap<>();
        try {
            for (String entry : callback.substring(REDIRECT.length()+1).split("&")) {
                String[] pair=entry.split("=",2);
                if (pair.length!=2) return null;
                String key=URLDecoder.decode(pair[0],"UTF-8");
                if (params.put(key,URLDecoder.decode(pair[1],"UTF-8"))!=null) return null;
            }
            if (!state.equals(params.get("state")) || params.containsKey("access_token") || params.containsKey("id_token"))
                return null;
            consumed=true;
            String code=params.get("code");
            if (params.containsKey("error") || code==null || code.isEmpty()) return "";
            return "grant_type=authorization_code&code="+encode(code)+"&client_id="+encode(clientId)
                +"&redirect_uri="+encode(REDIRECT)+"&code_verifier="+verifier;
        } catch (Exception e) { return null; }
    }

    JSONObject profile() throws Exception {
        return new JSONObject().put("url",searchUrl).put("authorizationEndpoint",authorizationUrl)
            .put("tokenEndpoint",tokenUrl).put("androidClientId",clientId).put("scope",scope);
    }

    static BrowserLogin fromProfile(JSONObject profile,String resumeAddress,long now) {
        return new BrowserLogin(profile.optString("url"),profile.optString("authorizationEndpoint"),
            profile.optString("tokenEndpoint"),profile.optString("androidClientId"),profile.optString("scope"),
            resumeAddress,now);
    }

    // Rebuild v1.3 settings from an allowlist. Never restore a saved bearer or session reference.
    static JSONObject publicSettings(JSONObject stored) throws Exception {
        if (stored.length()==0) return new JSONObject();
        try {
            return fromProfile(stored,"",0).profile();
        } catch (IllegalArgumentException incomplete) {
            // The old manual token option had only a search URL.
            JSONObject result=new JSONObject();
            try { result.put("url",https(stored.optString("url")).toString()); }
            catch (IllegalArgumentException ignored) { }
            return result;
        }
    }
}
