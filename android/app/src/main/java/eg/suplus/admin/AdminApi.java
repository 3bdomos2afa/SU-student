package eg.suplus.admin;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CancellationException;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class AdminApi {
    final Vault vault;
    private volatile HttpsURLConnection activeRequest;
    private final AtomicInteger epoch=new AtomicInteger();

    AdminApi(Vault vault) { this.vault = vault; }

    void cancel() {
        epoch.incrementAndGet();
        HttpsURLConnection conn = activeRequest;
        if (conn != null) conn.disconnect();
    }

    static String readLimited(InputStream stream) throws Exception {
        return readLimited(stream,8388608);
    }

    private static String readLimited(InputStream stream,int limit) throws Exception {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[16384];
            int count;
            while ((count = in.read(chunk)) != -1) {
                if (out.size() + count > limit) throw new IllegalArgumentException("حجم الاستجابة أكبر من الحد المسموح.");
                out.write(chunk, 0, count);
            }
            return out.toString("UTF-8");
        }
    }


    private HttpsURLConnection post(String target,String type) throws Exception {
        return open(BrowserLogin.https(target),"POST",type);
    }

    private HttpsURLConnection open(URI target,String method,String type) throws IOException {
        HttpsURLConnection connection=(HttpsURLConnection)target.toURL().openConnection();
        activeRequest=connection;
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(25000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Content-Type",type+"; charset=utf-8");
        connection.setRequestProperty("Accept","application/json");
        connection.setRequestProperty("Cache-Control","no-store");
        connection.setDoOutput("POST".equals(method));
        return connection;
    }

    void exchange(BrowserLogin session,String form) throws Exception {
        HttpsURLConnection connection=post(session.tokenUrl,"application/x-www-form-urlencoded");
        try {
            try (OutputStream out=connection.getOutputStream()) {
                out.write(form.getBytes(StandardCharsets.UTF_8));
            }
            if (connection.getResponseCode()!=200)
                throw new IllegalArgumentException("تعذّر إتمام تسجيل الدخول. راجع إعدادات تطبيق الإدارة.");
            JSONObject reply=new JSONObject(readLimited(connection.getInputStream(),65536));
            JSONObject auth=session.connection(reply,System.currentTimeMillis());
            vault.write("connection",auth.put("ref",UUID.randomUUID().toString()).toString());
        } finally {
            connection.disconnect();
            activeRequest=null;
        }
    }

    int ticket() { return epoch.get(); }

    JSONObject fetch(Records records,ReadPlan plan,String email,int ticket,PortalFlow.Progress progress) throws Exception {
        if (epoch.get()!=ticket) throw new CancellationException();
        String stored=vault.read("connection");
        if (stored.isEmpty()) throw new PortalFlow.Expired();
        JSONObject auth=new JSONObject(stored);
        String token=auth.optString("token");
        if (token.isEmpty()) throw new PortalFlow.Expired();
        if (!auth.has("ref")) vault.write("connection",auth.put("ref",UUID.randomUUID().toString()).toString());
        PortalFlow.Session session=new PortalFlow.Session(auth.getString("url"),auth.getString("ref"),
            auth.optLong("expiresAt",Long.MAX_VALUE));
        PortalFlow.Client client=new PortalFlow.Client() {
            public boolean cancelled() { return epoch.get()!=ticket; }

            public PortalFlow.Reply send(String key,String address,String student,String course) throws IOException {
                boolean lookup=key.equals("lookup");
                URI uri;
                try {
                    uri=lookup?BrowserLogin.https(session.lookup):plan.target(session.lookup,key,student,course);
                } catch (Exception invalid) { throw new IOException("Read route unavailable"); }
                HttpsURLConnection connection=open(uri,lookup?"POST":"GET","application/json");
                try {
                    if (cancelled()) throw new CancellationException();
                    connection.setRequestProperty("Authorization","Bearer "+token);
                    if (lookup) {
                        byte[] request;
                        try {
                            request=new JSONObject().put("email",address).toString().getBytes(StandardCharsets.UTF_8);
                        } catch (Exception invalid) { throw new IOException("Invalid lookup"); }
                        try (OutputStream out=connection.getOutputStream()) { out.write(request); }
                    }
                    int code=connection.getResponseCode();
                    InputStream input=code>=400?connection.getErrorStream():connection.getInputStream();
                    String raw="";
                    if (input!=null) {
                        try { raw=readLimited(input); }
                        catch (Exception e) {
                            if (code>=200 && code<300) throw new IOException("Unreadable response");
                        }
                    }
                    return new PortalFlow.Reply(code,raw);
                } finally {
                    connection.disconnect();
                    activeRequest=null;
                }
            }
        };
        try {
            return new PortalFlow(records,plan,session,client,progress).run(email);
        } catch (PortalFlow.Expired expired) {
            // Retain only configuration for the next interactive sign-in.
            auth.remove("token");
            auth.remove("ref");
            auth.remove("expiresAt");
            vault.write("connection",auth.toString());
            throw expired;
        }
    }

    boolean configure(String url, String token) {
        try {
            if (url.isEmpty()) {
                vault.write("connection", "");
                return true;
            }
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null
                    || !token.matches("[!-~]{12,4096}")) return false;
            vault.write("connection", new JSONObject().put("url",url).put("token",token).put("ref",UUID.randomUUID().toString()).toString());
            return true;
        } catch (Exception error) {
            return false;
        }
    }
}
