// In an annotation expression, as in Java code, an unqualified method call can refer to a method of
// an enclosing class, but a call with an explicit receiver cannot.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;

public class EnclosingClassMethodInExpression {

  @Pure
  static @Nullable Object outerStatic() {
    return null;
  }

  @Pure
  @Nullable Object outerInstance() {
    return null;
  }

  static class Super {
    @Pure
    @Nullable Object inherited() {
      return null;
    }
  }

  static class Bound extends Super {
    @RequiresNonNull("outerStatic()")
    void unqualified() {}
  }

  class Inner {
    @RequiresNonNull("outerInstance()")
    void unqualified() {}
  }

  @RequiresNonNull("#1.outerStatic()")
  // :: error: [flowexpr.parse.error.contract]
  static <T extends Bound> void typeVariable(T t) {}

  @RequiresNonNull("#1.outerStatic()")
  // :: error: [flowexpr.parse.error.contract]
  static void declaredType(Bound b) {}

  @RequiresNonNull("Bound.outerStatic()")
  // :: error: [flowexpr.parse.error.contract]
  static void className() {}

  @RequiresNonNull("#1.outerInstance()")
  // :: error: [flowexpr.parse.error.contract]
  static void innerClass(Inner i) {}

  @RequiresNonNull("#1.inherited()")
  static <T extends Bound> void inheritedByBound(T t) {}
}
