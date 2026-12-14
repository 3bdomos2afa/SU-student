package eg.suplus.admin;

import java.io.DataInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class PinCode {
    static final int MAX_TRIES=5;
    static final long COOLDOWN=30000;

    static boolean matches(char[] pin,InputStream input) throws Exception {
        try (DataInputStream data=new DataInputStream(input)) {
            if (pin.length!=4) return false;
            for (char digit:pin) if (digit<'0' || digit>'9') return false;
            int iterations=data.readInt();
            byte[] salt=new byte[16], expected=new byte[32];
            data.readFully(salt);
            data.readFully(expected);
            if (iterations!=120000 || data.read()!=-1) throw new IllegalArgumentException("Bad PIN asset");
            PBEKeySpec spec=new PBEKeySpec(pin,salt,iterations,256);
            try {
                byte[] actual=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
                return MessageDigest.isEqual(expected,actual);
            } finally {
                spec.clearPassword();
            }
        } finally {
            Arrays.fill(pin,'\0');
        }
    }
}
