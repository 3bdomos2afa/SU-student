package eg.suplus.admin;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class AdminApi {
    final Vault vault;
    private volatile HttpsURLConnection activeRequest;

    AdminApi(Vault vault) { this.vault = vault; }

    void cancel() {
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

    static final class SignInRequired extends Exception { }

    private HttpsURLConnection post(String target,String type) throws Exception {
        HttpsURLConnection connection=(HttpsURLConnection) BrowserLogin.https(target).toURL().openConnection();
        activeRequest=connection;
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(25000);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type",type+"; charset=utf-8");
        connection.setRequestProperty("Accept","application/json");
        connection.setRequestProperty("Cache-Control","no-store");
        connection.setDoOutput(true);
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
            vault.write("connection",auth.toString());
        } finally {
            connection.disconnect();
            activeRequest=null;
        }
    }

    JSONObject fetch(Records records, String email) throws Exception {
        HttpsURLConnection connection = null;
        try {
            JSONObject auth = new JSONObject(vault.read("connection"));
            if (auth.optLong("expiresAt",Long.MAX_VALUE)<=System.currentTimeMillis()) throw new SignInRequired();
            connection=post(auth.getString("url"),"application/json");
            connection.setRequestProperty("Authorization", "Bearer " + auth.getString("token"));
            byte[] data = new JSONObject().put("email", email).toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(data);
            }
            int status = connection.getResponseCode();
            if (status==401) throw new SignInRequired();
            if (status==403) throw new IllegalArgumentException("حساب الإدارة غير مصرح له بعرض هذا السجل.");
            if (status==404) throw new IllegalArgumentException("الطالب غير موجود في السجلات المصرح بها.");
            if (status!=200) throw new IllegalArgumentException("تعذّر استرجاع السجل من السيرفر.");
            return records.lookupResult(readLimited(connection.getInputStream()),email);
        } finally {
            if (connection != null) connection.disconnect();
            activeRequest = null;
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
            vault.write("connection", new JSONObject().put("url", url).put("token", token).toString());
            return true;
        } catch (Exception error) {
            return false;
        }
    }
}
