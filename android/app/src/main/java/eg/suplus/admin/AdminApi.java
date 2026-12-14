package eg.suplus.admin;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.io.IOException;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CancellationException;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class AdminApi {
    private final Vault vault;
    private final AdminSession session=new AdminSession();
    private volatile HttpsURLConnection activeRequest;
    private final AtomicInteger epoch=new AtomicInteger();

    AdminApi(Vault vault) { this.vault = vault; }

    void cancel() {
        synchronized (session) { epoch.incrementAndGet(); }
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

    JSONObject settings() throws Exception {
        String saved=vault.read("connection");
        if (saved.isEmpty()) return new JSONObject();
        JSONObject profile=BrowserLogin.publicSettings(new JSONObject(saved));
        String clean=profile.length()==0?"":profile.toString();
        if (!saved.equals(clean)) vault.write("connection",clean);
        return profile;
    }

    PortalFlow.Session active() {
        return session.active(System.currentTimeMillis(),SystemClock.elapsedRealtime());
    }

    void signOut() {
        cancel();
        session.clear();
    }

    void exchange(BrowserLogin login,String form,int ticket) throws Exception {
        if (epoch.get()!=ticket) throw new CancellationException();
        HttpsURLConnection connection=post(login.tokenUrl,"application/x-www-form-urlencoded");
        try {
            if (epoch.get()!=ticket) throw new CancellationException();
            try (OutputStream out=connection.getOutputStream()) {
                out.write(form.getBytes(StandardCharsets.UTF_8));
            }
            if (connection.getResponseCode()!=200)
                throw new IllegalArgumentException("تعذّر إتمام تسجيل الدخول. راجع إعدادات تطبيق الإدارة.");
            JSONObject reply=new JSONObject(readLimited(connection.getInputStream(),65536));
            synchronized (session) {
                if (epoch.get()!=ticket) throw new CancellationException();
                session.start(login,reply,System.currentTimeMillis(),SystemClock.elapsedRealtime());
            }
            try {
                vault.write("connection",login.profile().toString());
            } catch (Exception failure) {
                session.clear();
                throw failure;
            }
        } finally {
            connection.disconnect();
            activeRequest=null;
        }
    }

    int ticket() { return epoch.get(); }

    JSONObject fetch(Records records,ReadPlan plan,String email,int ticket,PortalFlow.Progress progress) throws Exception {
        if (epoch.get()!=ticket) throw new CancellationException();
        PortalFlow.Session current=active();
        if (current==null) throw new PortalFlow.Expired();
        PortalFlow.Client client=new PortalFlow.Client() {
            public boolean cancelled() { return epoch.get()!=ticket; }

            public PortalFlow.Reply send(String key,String address,String student,String course) throws IOException, PortalFlow.Expired {
                boolean lookup=key.equals("lookup");
                URI uri;
                try {
                    uri=lookup?BrowserLogin.https(current.lookup):plan.target(current.lookup,key,student,course);
                } catch (Exception invalid) { throw new IOException("Read route unavailable"); }
                HttpsURLConnection connection=open(uri,lookup?"POST":"GET","application/json");
                try {
                    if (cancelled()) throw new CancellationException();
                    connection.setRequestProperty("Authorization",session.authorization(current,
                        System.currentTimeMillis(),SystemClock.elapsedRealtime()));
                    if (lookup) {
                        byte[] request;
                        try {
                            request=new JSONObject().put("email",address).toString().getBytes(StandardCharsets.UTF_8);
                        } catch (Exception invalid) { throw new IOException("Invalid lookup"); }
                        try (OutputStream out=connection.getOutputStream()) { out.write(request); }
                    }
                    int code=connection.getResponseCode();
                    if (code==401) session.clear();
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
            return new PortalFlow(records,plan,current,client,progress).run(email);
        } catch (PortalFlow.Expired expired) {
            session.clear();
            throw expired;
        }
    }
}
