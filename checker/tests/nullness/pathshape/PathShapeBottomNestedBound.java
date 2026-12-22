// The Path Shape Checker checks a class that mentions no Path or File type and writes no path shape
// qualifier, if the class uses a declaration with a @PathShapeBottom upper bound that is nested
// within a type argument of a lower bound.

import java.util.List;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PathShapeBottom;

public class PathShapeBottomNestedBound {
  // The @Nullable annotation prevents a nullness error, so that only the path shape error remains.
  static void accept(List<? super List<List<? extends @PathShapeBottom @Nullable Object>>> x) {}
}

class PathShapeBottomNestedBoundClient {
  void m(List<List<List<?>>> arg) {
    // :: error: (argument)
    PathShapeBottomNestedBound.accept(arg);
  }
}
