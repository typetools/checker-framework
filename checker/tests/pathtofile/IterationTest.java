import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;

// Each element of a path is on the same file system as the path.
public class IterationTest {

  void defaultFileSystem(Path p) {
    for (Path element : p) {
      element.toFile();
    }
    for (@ToFileSupported Path element : p) {
      element.toFile();
    }
  }

  void maybe(@MaybeToFileSupported Path p) {
    for (Path element : p) {
      // :: error: (method.invocation)
      element.toFile();
    }
    // :: error: (enhancedfor)
    for (@ToFileSupported Path element : p) {}
  }

  void zip(Path zipFile) throws IOException {
    Path zipPath = FileSystems.newFileSystem(zipFile).getPath("a/b");
    for (Path element : zipPath) {
      // :: error: (method.invocation)
      element.toFile();
    }
  }

  // A path is an Iterable and a Comparable of paths with the same qualifier as the path.
  void supertypes(@MaybeToFileSupported Path maybe, Path dflt) {
    Iterable<@MaybeToFileSupported Path> i1 = maybe;
    Iterable<@ToFileSupported Path> i2 = dflt;
    // :: error: (assignment)
    Iterable<@ToFileSupported Path> i3 = maybe;
    Comparable<@MaybeToFileSupported Path> c1 = maybe;
    Comparable<@ToFileSupported Path> c2 = dflt;
    // :: error: (assignment)
    Comparable<@ToFileSupported Path> c3 = maybe;
    for (Path element : i2) {
      element.toFile();
    }
  }
}
