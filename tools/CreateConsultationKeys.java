import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPairGenerator;
import java.util.Base64;

/** Generate once in an access-restricted directory outside the project. */
public class CreateConsultationKeys {
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Provide a new directory path outside the project");
        Path dir=Path.of(args[0]).toAbsolutePath().normalize();
        if(dir.startsWith(Path.of("").toAbsolutePath().normalize()))throw new IllegalArgumentException("Choose a location outside this project");
        if(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
            Files.createDirectory(dir,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        else Files.createDirectory(dir);
        var keys=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var encoder=Base64.getEncoder();
        Files.writeString(dir.resolve("CONSULTATION_PRIVATE_KEY"),encoder.encodeToString(keys.getPrivate().getEncoded()),StandardOpenOption.CREATE_NEW);
        Files.writeString(dir.resolve("CONSULTATION_PUBLIC_KEY"),encoder.encodeToString(keys.getPublic().getEncoded()),StandardOpenOption.CREATE_NEW);
        System.out.println("Key pair saved. Protect the private file and configure both environment variables.");
    }
}
