package eg.suplus.admin;

import java.util.UUID;
import org.json.JSONObject;

/** The only owner of the live access token. The UI and results receive only Session metadata. */
final class AdminSession {
    private static final long DEFAULT_SECONDS=30*60;
    private String access;
    private PortalFlow.Session current;
    private long untilElapsed;

    synchronized void start(BrowserLogin login,JSONObject reply,long now,long elapsed) {
        Object token=reply.opt("access_token");
        if (reply.has("error") || !(token instanceof String) || ((String)token).length()>16384
                || !((String)token).matches("[A-Za-z0-9._~+/\\-]+=*")
                || !"Bearer".equalsIgnoreCase(reply.optString("token_type")))
            throw new IllegalArgumentException("لم تُصدر الخدمة رمز وصول للإدارة.");
        long seconds=DEFAULT_SECONDS;
        if (reply.has("expires_in")) {
            String value=reply.optString("expires_in");
            if (!value.matches("[0-9]{1,16}")) throw new IllegalArgumentException("مدة الجلسة غير صحيحة.");
            seconds=Long.parseLong(value);
        }
        if (seconds<=0 || seconds>(Long.MAX_VALUE-Math.max(now,elapsed))/1000)
            throw new IllegalArgumentException("صلاحية تسجيل الدخول منتهية.");
        current=new PortalFlow.Session(login.searchUrl,UUID.randomUUID().toString(),now+seconds*1000);
        untilElapsed=elapsed+seconds*1000;
        access=(String)token;
    }

    synchronized PortalFlow.Session active(long now,long elapsed) {
        if (current!=null && (now>=current.expiresAt || elapsed>=untilElapsed)) clear();
        return current;
    }

    synchronized String authorization(PortalFlow.Session expected,long now,long elapsed) throws PortalFlow.Expired {
        if (expected==null || active(now,elapsed)!=expected) throw new PortalFlow.Expired();
        return "Bearer "+access;
    }

    synchronized void clear() {
        current=null;
        access=null;
        untilElapsed=0;
    }
}
