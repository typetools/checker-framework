// With -AinvariantArrays, the Path Shape Checker checks a class that mentions no Path or File type
// and writes no path shape qualifier.  Such a class can store a path of arbitrary shape in an array
// whose component type is a type variable, which might stand for `@HasName Path`.

import java.nio.file.Path;
import org.checkerframework.checker.nullness.qual.HasName;

public class PathShapeInvariantArrays {
  void m(@HasName Path[] named, Path p) {
    PathShapeInvariantArraysStore.store(named, p);
    named[0].getFileName().toString();
  }
}

class PathShapeInvariantArraysStore {
  static <N extends Object> void store(N[] a, Object x) {
    // :: error: (assignment)
    Object[] o = a;
    o[0] = x;
  }
}
