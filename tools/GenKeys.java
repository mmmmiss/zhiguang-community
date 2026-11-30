import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

/**
 * 生成 RS256 所需的 RSA 2048 密钥对（PKCS#8 私钥 + X.509 公钥）。
 * 私钥不入库，克隆仓库后先跑一次本工具。
 *
 * 用法：java tools/GenKeys.java backend/src/main/resources/keys
 */
public class GenKeys {

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "backend/src/main/resources/keys");
        Files.createDirectories(dir);

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        Base64.Encoder encoder = Base64.getMimeEncoder(64, "\n".getBytes());
        String privatePem = "-----BEGIN PRIVATE KEY-----\n"
                + encoder.encodeToString(keyPair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        String publicPem = "-----BEGIN PUBLIC KEY-----\n"
                + encoder.encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";

        Files.writeString(dir.resolve("private.pem"), privatePem);
        Files.writeString(dir.resolve("public.pem"), publicPem);
        System.out.println("已生成密钥到 " + dir.toAbsolutePath());
    }
}
