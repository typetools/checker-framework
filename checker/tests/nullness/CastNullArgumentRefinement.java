// The store does not retain a refinement of a method call that has a cast of `null` as an argument.
// The method might read a static field, and if the method is static, then no side effect would
// discard the refinement.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class CastNullArgumentRefinement {

  static class Box {}

  static @Nullable Object global = new Object();

  @Pure
  static @Nullable Object lookup(@Nullable Box ignored) {
    return global;
  }

  @Pure
  static @Nullable Object lookup2(@Nullable Box ignored, Object o) {
    return global;
  }

  static void clearGlobal() {
    global = null;
  }

  @SideEffectsOnly("CastNullArgumentRefinement.global")
  static void clearOnlyGlobal() {
    global = null;
  }

  void impureCall() {
    if (lookup((Box) null) != null) {
      clearGlobal();
      // :: error: (dereference.of.nullable)
      lookup((Box) null).toString();
    }
  }

  void sideEffectsOnlyCall(Object o) {
    if (lookup2((Box) null, o) != null) {
      clearOnlyGlobal();
      // :: error: (dereference.of.nullable)
      lookup2((Box) null, o).toString();
    }
  }
}
