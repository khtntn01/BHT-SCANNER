import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;
import java.util.Scanner;

/**
 * Author License Key Generator & Extension Tool for BHT SCANNER (Bui Hoang Thuan).
 * Uses ECDSA P-256 (SHA256withECDSA) with private key kept strictly local (bht-license-private.pkcs8).
 */
public class BhtKeyTool {
    private static final String PRIVATE_KEY_FILE = "bht-license-private.pkcs8";
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "init-keypair".equalsIgnoreCase(args[0])) {
            initOrShowPublicKey();
            return;
        }
        if (args.length >= 2) {
            String key = generateKey(args[0], args[1]);
            System.out.println(key);
            return;
        }

        // Interactive author console
        if (!new File(PRIVATE_KEY_FILE).exists()) {
            System.out.println("Khong tim thay " + PRIVATE_KEY_FILE + " - vui long chay tu thu muc goc du an!");
            return;
        }
        Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);
        System.out.println("===================================================");
        System.out.println("  BHT SCANNER - CONG CU CAP & GIA HAN KEY BAN QUYEN");
        System.out.println("===================================================");
        System.out.print("Nhap Ma thiet bi (vd: BHT-1A2B-3C4D-5E6F, hoac ALL cho moi may): ");
        String device = sc.nextLine().trim();
        if (device.isEmpty()) device = "ALL";
        System.out.print("Nhap thoi han (so ngay vd: 30, 365 | ngay YYYYMMDD vd: 20271231 | hoac PERM = vinh vien): ");
        String expiryArg = sc.nextLine().trim();
        if (expiryArg.isEmpty()) expiryArg = "30";

        String licenseKey = generateKey(device, expiryArg);
        System.out.println("\n>>> KEY BAN QUYEN DA TAO:");
        System.out.println(licenseKey);
        System.out.println("\n>>> Hoac dan vao muc \"licenses\" trong file licenses.json tren GitHub:");
        System.out.println("  \"" + normalizeDevice(device) + "\": \"" + licenseKey + "\"");
    }

    private static void initOrShowPublicKey() throws Exception {
        File privFile = new File(PRIVATE_KEY_FILE);
        PublicKey pub;
        if (privFile.exists()) {
            byte[] pkcs8 = Base64.getDecoder().decode(Files.readString(privFile.toPath(), StandardCharsets.US_ASCII).trim());
            // Re-derive isn't directly on PrivateKey without EC params, so only generate once if missing
            System.out.println("PRIVATE_KEY_ALREADY_EXISTS");
            return;
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();
        String privB64 = Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded());
        Files.writeString(privFile.toPath(), privB64, StandardCharsets.US_ASCII);
        pub = kp.getPublic();
        String pubB64 = Base64.getEncoder().encodeToString(pub.getEncoded());
        System.out.println("PUBLIC_KEY_SPKI_B64=" + pubB64);
    }

    private static String normalizeDevice(String raw) {
        String s = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "");
        return s.isEmpty() ? "ALL" : s;
    }

    public static String generateKey(String rawDevice, String rawExpiry) throws Exception {
        File privFile = new File(PRIVATE_KEY_FILE);
        if (!privFile.exists()) {
            throw new IllegalStateException("Missing private key file: " + privFile.getAbsolutePath());
        }
        String b64 = Files.readString(privFile.toPath(), StandardCharsets.US_ASCII).trim();
        PrivateKey priv = KeyFactory.getInstance("EC")
            .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(b64)));

        String device = normalizeDevice(rawDevice);
        String expToken;
        String arg = rawExpiry.trim().toUpperCase(Locale.ROOT);
        if ("PERM".equals(arg) || "FOREVER".equals(arg) || "VINHVIEN".equals(arg)) {
            expToken = "PERM";
        } else if (arg.matches("\\d{8}")) {
            LocalDate.parse(arg, YYYYMMDD);
            expToken = arg;
        } else {
            int days = Integer.parseInt(arg);
            if (days < 0) throw new IllegalArgumentException("Days must be >= 0");
            expToken = LocalDate.now().plusDays(days).format(YYYYMMDD);
        }

        String payload = "BHT1|" + device + "|" + expToken;
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(priv);
        sig.update(payload.getBytes(StandardCharsets.UTF_8));
        byte[] sigBytes = sig.sign();

        Base64.Encoder urlEnc = Base64.getUrlEncoder().withoutPadding();
        return "BHT1." +
            urlEnc.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) +
            "." +
            urlEnc.encodeToString(sigBytes);
    }
}
