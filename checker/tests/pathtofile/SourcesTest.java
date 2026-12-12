import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;

// Sources of paths on the default file system, and of paths of unknown provenance.
public class SourcesTest {

  void defaultFileSystem(File f) throws IOException {
    Path.of("a").toFile();
    Path.of("a", "b").toFile();
    Paths.get("a").toFile();
    Paths.get("a", "b").toFile();
    f.toPath().toFile();
    FileSystems.getDefault().getPath("a").toFile();
    Files.createTempFile("pre", ".suf").toFile();
    Files.createTempDirectory("pre").toFile();
    @ToFileSupported FileSystem fs = FileSystems.getDefault();
  }

  void unknownProvenance(URI uri, Path zipFile) throws IOException {
    // :: error: (method.invocation)
    Path.of(uri).toFile();
    // :: error: (method.invocation)
    Paths.get(uri).toFile();
    // :: error: (assignment)
    @ToFileSupported FileSystem fs1 = FileSystems.getFileSystem(uri);
    // :: error: (assignment)
    @ToFileSupported FileSystem fs2 = FileSystems.newFileSystem(zipFile);
  }

  void zipFileSystem(Path zipFile) throws IOException {
    FileSystem zipfs = FileSystems.newFileSystem(zipFile);
    Path zipPath = zipfs.getPath("a");
    // :: error: (method.invocation)
    zipPath.toFile();
    // :: error: (method.invocation)
    zipfs.getPath("a").toFile();
  }

  void maybeParameter(@MaybeToFileSupported Path p) {
    // :: error: (method.invocation)
    p.toFile();
  }

  // An unannotated parameter is @ToFileSupported.
  void unannotatedParameter(Path p) {
    p.toFile();
  }

  void callUnannotatedParameter(Path zipFile) throws IOException {
    unannotatedParameter(Path.of("a"));
    Path zipPath = FileSystems.newFileSystem(zipFile).getPath("a");
    // :: error: (argument)
    unannotatedParameter(zipPath);
  }

  // An unannotated return type is @ToFileSupported.
  Path unannotatedReturn(Path zipFile) throws IOException {
    if (zipFile.isAbsolute()) {
      return Path.of("a");
    }
    // :: error: (return)
    return FileSystems.newFileSystem(zipFile).getPath("a");
  }

  // An unannotated field is @ToFileSupported.
  Path field = Path.of("a");

  void assignField(@MaybeToFileSupported Path p) {
    field.toFile();
    // :: error: (assignment)
    field = p;
  }
}
