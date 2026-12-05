import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.PolyToFileSupported;

// Methods whose result is on the same file system as an argument.
public class PolyTest {

  void pathMethodsDefault(Path p) throws IOException {
    p.getRoot().toFile();
    p.getFileName().toFile();
    p.getParent().toFile();
    p.getName(0).toFile();
    p.subpath(0, 1).toFile();
    p.normalize().toFile();
    p.resolve("a").toFile();
    p.resolve(Path.of("a")).toFile();
    p.resolveSibling("a").toFile();
    p.resolveSibling(Path.of("a")).toFile();
    p.relativize(Path.of("a")).toFile();
    p.toAbsolutePath().toFile();
    p.toRealPath().toFile();
    p.getFileSystem().getPath("a").toFile();
    p.iterator().next().toFile();
  }

  void pathMethodsMaybe(@MaybeToFileSupported Path p) throws IOException {
    // :: error: (method.invocation)
    p.getRoot().toFile();
    // :: error: (method.invocation)
    p.getFileName().toFile();
    // :: error: (method.invocation)
    p.getParent().toFile();
    // :: error: (method.invocation)
    p.getName(0).toFile();
    // :: error: (method.invocation)
    p.subpath(0, 1).toFile();
    // :: error: (method.invocation)
    p.normalize().toFile();
    // :: error: (method.invocation)
    p.resolve("a").toFile();
    // :: error: (method.invocation)
    p.resolveSibling("a").toFile();
    // :: error: (method.invocation)
    p.toAbsolutePath().toFile();
    // :: error: (method.invocation)
    p.toRealPath().toFile();
    // :: error: (method.invocation)
    p.getFileSystem().getPath("a").toFile();
    // :: error: (method.invocation)
    p.iterator().next().toFile();
  }

  // The result of resolve(Path) and relativize(Path) is @MaybeToFileSupported if either the
  // receiver or the argument is.
  void resolveMaybeArgument(Path p, @MaybeToFileSupported Path other) {
    // :: error: (method.invocation)
    p.resolve(other).toFile();
    // :: error: (method.invocation)
    p.resolveSibling(other).toFile();
    // :: error: (method.invocation)
    p.relativize(other).toFile();
  }

  void fileSystemMethods(FileSystem fs, Path p) {
    for (Path root : FileSystems.getDefault().getRootDirectories()) {
      root.toFile();
    }
    for (Path root : fs.getRootDirectories()) {
      // :: error: (method.invocation)
      root.toFile();
    }
    for (Path root : p.getFileSystem().getRootDirectories()) {
      root.toFile();
    }
  }

  void filesMethodsDefault(Path p, Path q) throws IOException {
    Files.createFile(p).toFile();
    Files.createDirectory(p).toFile();
    Files.createDirectories(p).toFile();
    Files.createTempFile(p, "pre", ".suf").toFile();
    Files.createTempDirectory(p, "pre").toFile();
    Files.createSymbolicLink(p, q).toFile();
    Files.createLink(p, q).toFile();
    Files.copy(q, p).toFile();
    Files.move(q, p).toFile();
    Files.readSymbolicLink(p).toFile();
    Files.setAttribute(p, "a", "b").toFile();
    Files.setLastModifiedTime(p, FileTime.fromMillis(0)).toFile();
    Files.write(p, new byte[0]).toFile();
    Files.write(p, List.of("a")).toFile();
    Files.writeString(p, "a").toFile();
    try (Stream<Path> s = Files.list(p)) {
      s.forEach(x -> x.toFile());
    }
    try (Stream<Path> s = Files.walk(p)) {
      s.forEach(x -> x.toFile());
    }
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
      for (Path x : ds) {
        x.toFile();
      }
    }
  }

  void filesMethodsMaybe(@MaybeToFileSupported Path p, Path q) throws IOException {
    // :: error: (method.invocation)
    Files.createFile(p).toFile();
    // :: error: (method.invocation)
    Files.createTempFile(p, "pre", ".suf").toFile();
    // :: error: (method.invocation)
    Files.readSymbolicLink(p).toFile();
    // :: error: (method.invocation)
    Files.writeString(p, "a").toFile();
    // The result of copy() is its target argument, which is q.
    Files.copy(p, q).toFile();
    // :: error: (method.invocation)
    Files.copy(q, p).toFile();
    try (Stream<@MaybeToFileSupported Path> s = Files.list(p)) {
      // :: error: (method.invocation)
      s.forEach(x -> x.toFile());
    }
    try (DirectoryStream<@MaybeToFileSupported Path> ds = Files.newDirectoryStream(p)) {
      for (Path x : ds) {
        // :: error: (method.invocation)
        x.toFile();
      }
    }
  }

  void storeMaybeInDefaultCollection(@MaybeToFileSupported Path p) throws IOException {
    // :: error: (assignment)
    Stream<Path> s = Files.list(p);
  }

  @PolyToFileSupported
  Path userPoly(@PolyToFileSupported Path p) {
    return p.getParent();
  }

  void callUserPoly(Path p, @MaybeToFileSupported Path m) {
    userPoly(p).toFile();
    // :: error: (method.invocation)
    userPoly(m).toFile();
  }
}
