package eg.suplus.admin;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class PinCodeTest {
    public static void main(String[] args) throws Exception {
        char[] pin=System.getenv("SU_ADMIN_PIN").toCharArray();
        if (pin.length!=4) throw new AssertionError("PIN length");
        char[] wrong=pin.clone();
        wrong[0]=wrong[0]=='9'?'0':(char)(wrong[0]+1);
        for (String path:args) {
            if (path.endsWith(".apk") || path.endsWith(".aab")) {
                try (ZipFile zip = new ZipFile(path)) {
                    String entry=path.endsWith(".apk")?"assets/unlock.bin":"base/assets/unlock.bin";
                    verify(pin,wrong,()->zip.getInputStream(zip.getEntry(entry)));
                }
            } else verify(pin,wrong,()->Files.newInputStream(Path.of(path)));
            System.out.println("PIN checks passed for "+path);
        }
    }

    interface Source { InputStream open() throws Exception; }

    static void verify(char[] pin,char[] wrong,Source source) throws Exception {
        char[] attempt=pin.clone();
        if (!PinCode.matches(attempt,source.open())) throw new AssertionError("Rejected configured PIN");
        for (char c:attempt) if (c!=0) throw new AssertionError("Uncleared input");
        if (PinCode.matches(wrong.clone(),source.open())) throw new AssertionError("Accepted wrong PIN");
        if (PinCode.matches(new char[0],source.open())) throw new AssertionError("Accepted empty PIN");
    }
}
