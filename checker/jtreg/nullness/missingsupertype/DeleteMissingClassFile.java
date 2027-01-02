import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Deletes the class file for {@code lib.Missing}. */
public class DeleteMissingClassFile {
  public static void main(String[] args) throws Exception {
    Path classFile = Paths.get(System.getProperty("test.classes"), "lib", "Missing.class");
    Files.delete(classFile);
  }
}
