// At a call that passes several arguments to a varargs formal parameter, a postcondition about an
// element of the parameter describes the array that the call site creates, not the corresponding
// argument:  the callee might have assigned to the array element.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class VarargsElementPostcondition {

  @EnsuresNonNull("#1[0]")
  static void init(@Nullable Object... xs) {
    xs[0] = new Object();
  }

  void argumentIsNotRefined(@Nullable Object x, @Nullable Object y) {
    init(x, y);
    // :: error: (dereference.of.nullable)
    x.toString();
  }

  void elementIsRefined(@Nullable Object[] a) {
    init(a);
    a[0].toString();
  }
}
