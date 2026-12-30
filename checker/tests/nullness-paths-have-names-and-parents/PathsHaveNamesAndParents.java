// Tests the stub file paths-have-names-and-parents.astub, which makes the methods that return a
// path's name or parent return @NonNull.

import java.io.File;
import java.nio.file.Path;

public class PathsHaveNamesAndParents {

  void path(Path p) {
    p.getFileName().toString();
    p.getParent().toString();
    p.getParent().getParent().toString();
  }

  void file(File f) {
    f.getParent().toString();
    f.getParentFile().toString();
  }

  void nullTest(Path p) {
    Path parent = p.getParent();
    if (parent != null) {
      parent.toString();
    }
  }

  // The stub file does not affect other methods.
  void otherMethods(Path p, File f) {
    // :: error: (dereference.of.nullable)
    p.getRoot().toString();
    // :: error: (dereference.of.nullable)
    f.list().toString();
  }
}
