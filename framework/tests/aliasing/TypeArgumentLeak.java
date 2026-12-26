// The annotations on the declaration of a formal parameter determine whether a method leaks its
// argument.  A type argument has no effect on what the method does.

import org.checkerframework.common.aliasing.qual.*;

public class TypeArgumentLeak {

  static <T> void leak(T t) {}

  @SafeVarargs
  static <T> void leakVarargs(T... ts) {}

  public @Unique TypeArgumentLeak(int i) {
    // :: error: [unique.leaked]
    TypeArgumentLeak.<@NonLeaked Object>leak(this);
  }

  public @Unique TypeArgumentLeak(String s) {
    // :: error: [unique.leaked]
    TypeArgumentLeak.<@NonLeaked Object>leakVarargs(s, this);
  }

  public @Unique TypeArgumentLeak(NonLeakingReceiver<@NonLeaked Object> r) {
    // :: error: [unique.leaked]
    r.leak(this);
  }

  static class NonLeakingReceiver<T> {
    void leak(@NonLeaked NonLeakingReceiver<T> this, T t) {}
  }
}
