import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.BiPredicate;
import java.util.stream.Stream;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;

// A callback receives paths on the same file system as the start path.
public class CallbacksTest {

  static class ToFileVisitor extends SimpleFileVisitor<Path> {
    @Override
    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
      file.toFile();
      return FileVisitResult.CONTINUE;
    }
  }

  void walkFileTree(Path p, @MaybeToFileSupported Path m) throws IOException {
    Files.walkFileTree(p, new ToFileVisitor());
    // :: error: (argument)
    Files.walkFileTree(m, new ToFileVisitor());
  }

  void newDirectoryStream(Path p, @MaybeToFileSupported Path m) throws IOException {
    DirectoryStream.Filter<Path> filter = entry -> entry.toFile().isFile();
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(p, filter)) {}
    // :: error: (argument)
    try (DirectoryStream<@MaybeToFileSupported Path> ds = Files.newDirectoryStream(m, filter)) {}
  }

  void find(Path p, @MaybeToFileSupported Path m) throws IOException {
    BiPredicate<Path, BasicFileAttributes> matcher = (q, attrs) -> q.toFile().isFile();
    try (Stream<Path> s = Files.find(p, 1, matcher)) {}
    // :: error: (argument)
    try (Stream<@MaybeToFileSupported Path> s = Files.find(m, 1, matcher)) {}
  }

  void lambdas(Path p, @MaybeToFileSupported Path m) throws IOException {
    try (Stream<Path> s = Files.find(p, 1, (q, attrs) -> q.toFile().isFile())) {}
    try (Stream<@MaybeToFileSupported Path> s =
        // :: error: (method.invocation)
        Files.find(m, 1, (q, attrs) -> q.toFile().isFile())) {}
  }
}
