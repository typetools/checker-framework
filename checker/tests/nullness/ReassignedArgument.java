// After a call, an argument that was passed to a @NonNull formal parameter is non-null, unless a
// later argument reassigned it.

import org.checkerframework.checker.nullness.qual.*;

public class ReassignedArgument {
  static void m(@NonNull Object a, boolean b) {}

  void reassigned() {
    @Nullable Object x = new Object();
    m(x, (x = null) == null);
    // :: error: [dereference.of.nullable]
    x.toString();
  }

  void notReassigned(@Nullable Object x) {
    // :: error: [argument]
    m(x, true);
    x.toString();
  }

  void otherReassigned(@Nullable Object x, @Nullable Object y) {
    // :: error: [argument]
    m(x, (y = null) == null);
    x.toString();
  }
}
