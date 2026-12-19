// A qualified class instance creation, such as `outer.new Inner(x = "ready")`, throws a
// NullPointerException for a null qualifying expression before it evaluates the arguments.  So a
// handler of that exception does not see the effects of the arguments.

import org.checkerframework.checker.nullness.qual.Nullable;

public class QualifiedNewNullEnclosingInstance {

  class Inner {
    Inner(String s) {}
  }

  void argumentNotEvaluated(@Nullable QualifiedNewNullEnclosingInstance outer) {
    @Nullable String x = null;
    try {
      // :: error: (dereference.of.nullable)
      outer.new Inner(x = "ready");
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      x.toString();
    }
  }
}
