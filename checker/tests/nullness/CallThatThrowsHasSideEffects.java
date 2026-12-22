// A method might have side effects before it throws an exception, so a `catch` or `finally` block
// must not use a refinement that the call might have invalidated.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

class CallThatThrowsHasSideEffects {

  @Nullable Object f = "a";

  @Nullable Object g = "a";

  final @Nullable Object finalField;

  @MonotonicNonNull Object monotonic;

  @Nullable Object @Nullable [] array = new @Nullable Object[] {"a"};

  CallThatThrowsHasSideEffects(@Nullable Object o) {
    finalField = o;
  }

  void clearAndThrow() {
    f = null;
    throw new RuntimeException();
  }

  void clearAndThrowChecked() throws Exception {
    f = null;
    throw new Exception();
  }

  @SideEffectsOnly("this.f")
  void clearOnlyF() {
    f = null;
    throw new RuntimeException();
  }

  @SideEffectFree
  void sideEffectFree() {
    throw new RuntimeException();
  }

  @EnsuresNonNull("f")
  void setF() {
    f = "b";
  }

  @Pure
  @Nullable Object getF() {
    return f;
  }

  void inCatch() {
    if (f != null) {
      try {
        clearAndThrow();
      } catch (RuntimeException e) {
        // :: error: [dereference.of.nullable]
        f.toString();
      }
    }
  }

  void inCatchChecked() {
    if (f != null) {
      try {
        clearAndThrowChecked();
      } catch (Exception e) {
        // :: error: [dereference.of.nullable]
        f.toString();
      }
    }
  }

  void inFinally() {
    if (f != null) {
      try {
        clearAndThrow();
      } finally {
        // :: error: [dereference.of.nullable]
        f.toString();
      }
    }
  }

  void pureMethodResult() {
    if (getF() != null) {
      try {
        clearAndThrow();
      } catch (RuntimeException e) {
        // :: error: [dereference.of.nullable]
        getF().toString();
      }
    }
  }

  void arrayElement(@Nullable Object[] a) {
    if (a[0] != null) {
      try {
        clearAndThrow();
      } catch (RuntimeException e) {
        // :: error: [dereference.of.nullable]
        a[0].toString();
      }
    }
  }

  // The postcondition of a method holds only if the method returns normally.
  void postcondition() {
    try {
      setF();
      f.toString();
    } catch (RuntimeException e) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  // The remaining methods are correct, because the call cannot invalidate the refinement.

  void sideEffectsOnly() {
    if (f != null && g != null) {
      try {
        clearOnlyF();
      } catch (RuntimeException e) {
        g.toString();
        // :: error: [dereference.of.nullable]
        f.toString();
      }
    }
  }

  void sideEffectFreeCall() {
    if (f != null) {
      try {
        sideEffectFree();
      } catch (RuntimeException e) {
        f.toString();
      }
    }
  }

  // The call to `getF()` within the `try` block has no side effects, so if that call throws an
  // exception, what is known about `getF()` still holds.
  void pureCallThrows() {
    if (getF() != null) {
      try {
        getF();
      } finally {
        getF().toString();
      }
    }
  }

  void unmodifiable(@Nullable Object param) {
    if (param != null && finalField != null && monotonic != null) {
      try {
        clearAndThrow();
      } catch (RuntimeException e) {
        param.toString();
        finalField.toString();
        monotonic.toString();
      }
    }
  }
}
