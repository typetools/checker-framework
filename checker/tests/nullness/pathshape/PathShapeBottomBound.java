// The Path Shape Checker checks a class that mentions no Path or File type and writes no path shape
// qualifier, if the class uses a declaration whose upper bound is @PathShapeBottom.

import org.checkerframework.checker.nullness.qual.PathShapeBottom;

public class PathShapeBottomBound {
  static <T extends @PathShapeBottom Object> void accept(T x) {}
}

class PathShapeBottomBoundClient {
  void m() {
    // :: error: (type.argument)
    PathShapeBottomBound.<Object>accept(new Object());
  }
}
