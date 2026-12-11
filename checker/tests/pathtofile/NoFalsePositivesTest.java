import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;

// Uses of a path that does not support toFile(), which the checker does not flag.
public class NoFalsePositivesTest {

  void jdkMethods(Path zipFile) throws IOException {
    Path zipPath = FileSystems.newFileSystem(zipFile).getPath("a");
    Files.exists(zipPath);
    Files.isDirectory(zipPath);
    Files.readAllBytes(zipPath);
    Files.readString(zipPath);
    Files.newBufferedReader(zipPath);
    Files.delete(zipPath);
    Files.size(zipPath);
    Files.isSameFile(zipPath, Path.of("a"));
  }

  void receivers(@MaybeToFileSupported Path p, Path q) {
    p.getFileName();
    p.startsWith("a");
    p.startsWith(q);
    p.endsWith(q);
    p.isAbsolute();
    p.getNameCount();
    p.toUri();
    p.toString();
    p.equals(q);
    p.hashCode();
    p.compareTo(q);
    q.compareTo(p);
    q.startsWith(p);
  }

  void objectParameters(@MaybeToFileSupported Path p, Map<Object, String> map) {
    System.out.println(p);
    String.valueOf(p);
    String s = "path: " + p;
    map.get(p);
    Objects.equals(p, Path.of("a"));
    Objects.requireNonNull(p);
    Object o = p;
  }

  // A cast from Object yields a @MaybeToFileSupported path.
  void cast(Object o) {
    Path p = (Path) o;
    // :: error: (method.invocation)
    p.toFile();
  }

  <T extends Comparable<T>> T max(T a, T b) {
    return a.compareTo(b) >= 0 ? a : b;
  }

  void explicitUpperBound(@MaybeToFileSupported Path p, @MaybeToFileSupported Path q) {
    Path m = max(p, q);
    // :: error: (method.invocation)
    m.toFile();
  }

  void explicitUpperBoundDefault(Path p, Path q) {
    max(p, q).toFile();
  }

  <T extends Comparable<T> & java.io.Serializable> T intersectionBound(T a) {
    return a;
  }

  void intersection(String s) {
    intersectionBound(s);
  }

  void collections(@MaybeToFileSupported Path p) {
    List<@MaybeToFileSupported Path> list = new ArrayList<>();
    list.add(p);
    list.contains(p);
    Map<@MaybeToFileSupported Path, String> map = new HashMap<>();
    map.put(p, "a");
    List<Path> defaultList = new ArrayList<>();
    // :: error: (argument)
    defaultList.add(p);
    defaultList.contains(p);
  }
}
