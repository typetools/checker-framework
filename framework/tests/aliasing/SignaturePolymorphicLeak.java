// Calls to a signature polymorphic method, whose arguments are not passed in a varargs array.

import java.lang.invoke.MethodHandle;
import org.checkerframework.common.aliasing.qual.*;

public class SignaturePolymorphicLeak {
  public @Unique SignaturePolymorphicLeak(MethodHandle h) throws Throwable {
    // :: error: [unique.leaked]
    h.invokeExact(this);
  }

  public @Unique SignaturePolymorphicLeak(MethodHandle h, Object o) throws Throwable {
    // :: error: [unique.leaked]
    h.invokeExact(o, this);
  }

  public @Unique SignaturePolymorphicLeak(MethodHandle h, int i) throws Throwable {
    // The receiver of `invokeExact` is not @NonLeaked.
    // :: error: [unique.leaked]
    h.invokeExact(i, 2L);
  }

  // As annotated in stubfile.astub, String() has type @Unique @NonLeaked.

  void leakArgument(MethodHandle h) throws Throwable {
    String s = new String();
    isUnique(s);
    h.invokeExact(1, s);
    // :: error: [argument]
    isUnique(s);
  }

  void leakArgumentToResult(MethodHandle h) throws Throwable {
    String s = new String();
    isUnique(s);
    Object r = h.invoke(s, 1);
    // :: error: [argument]
    isUnique(s);
  }

  static void isUnique(@NonLeaked @Unique Object o) {}
}
