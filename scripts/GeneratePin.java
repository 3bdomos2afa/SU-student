import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Runs on the build host. Neither the PIN nor its verifier is tracked in Git. */
public class GeneratePin {
    public static void main(String[] args) throws Exception {
        String pin=System.getenv("SU_ADMIN_PIN");
        if (pin==null || !pin.matches("[0-9]{4}"))
            throw new IllegalArgumentException("Define SU_ADMIN_PIN as a secret containing four ASCII digits.");
        byte[] salt=new byte[16];
        new SecureRandom().nextBytes(salt);
        int iterations=120000;
        PBEKeySpec spec=new PBEKeySpec(pin.toCharArray(),salt,iterations,256);
        try {
            byte[] hash=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Path dest=Path.of(args[0]).toAbsolutePath();
            Files.createDirectories(dest.getParent());
            Files.write(dest,ByteBuffer.allocate(52).putInt(iterations).put(salt).put(hash).array());
        } finally {
            spec.clearPassword();
        }
    }
}
