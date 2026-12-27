// File methodhandle.astub annotates the parameter of `MethodHandle.invokeExact` as
// `@NonNull Object...`.  After a call, an argument is non-null unless a later argument reassigned
// it.

import java.lang.invoke.MethodHandle;
import org.checkerframework.checker.nullness.qual.*;

public class SignaturePolymorphicReassignedArgument {
  void reassignedFirst(MethodHandle h) throws Throwable {
    @Nullable Object x = new Object();
    h.invokeExact(x, (x = null) == null);
    // :: error: [dereference.of.nullable]
    x.toString();
  }

  void reassignedSecond(MethodHandle h) throws Throwable {
    @Nullable Object x = new Object();
    h.invokeExact(0, x, (x = null) == null);
    // :: error: [dereference.of.nullable]
    x.toString();
  }

  void notReassigned(MethodHandle h, @Nullable Object x) throws Throwable {
    // :: error: [argument]
    h.invokeExact(0, x, 1);
    x.toString();
  }

  void otherReassigned(MethodHandle h, @Nullable Object x, @Nullable Object y) throws Throwable {
    // :: error: [argument]
    h.invokeExact(0, x, (y = null) == null);
    x.toString();
  }
}
