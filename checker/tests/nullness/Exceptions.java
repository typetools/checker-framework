import org.checkerframework.checker.nullness.qual.*;

public class Exceptions {
  void exceptionParam(@Nullable Exception m) {
    // :: error: [dereference.of.nullable]
    m.getClass(); // should emit error
  }

  void nonnullExceptionParam(@NonNull Exception m) {
    m.getClass();
  }

  void exception(@Nullable Exception m) {
    try {
      throwException();
    } catch (Exception e) {
      e.getClass();
      // :: error: [dereference.of.nullable]
      m.getClass(); // should emit error
    }
  }

  void throwException() {
    int a = 0;
    if (a == 0) {
      // :: error: [throwing.nullable]
      throw null;
    } else if (a == 1) {
      RuntimeException e = null;
      // :: error: [throwing.nullable]
      throw e;
    } else {
      RuntimeException e = new RuntimeException();
      throw e;
    }
  }

  void reassignException() {
    try {
      throwException();
    } catch (RuntimeException e) {
      // :: error: [assignment]
      e = null;
      throw e;
    }
  }

  // `throw null` throws a NullPointerException.
  void throwNullInTryCatch() {
    try {
      // :: error: [throwing.nullable]
      throw null;
    } catch (NullPointerException e) {
    }
  }

  // The NullPointerException handler is reachable, so the checker reports the dereference of the
  // null `o` in it.  The checker does not check a dereference in unreachable code, so the expected
  // error would be missing if the handler were unreachable.
  void throwNullReachesHandler() {
    @Nullable Object o = null;
    try {
      // :: error: [throwing.nullable]
      throw null;
    } catch (NullPointerException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  void throwNullInTryFinallyInTryCatch() {
    try {
      try {
        // :: error: [throwing.nullable]
        throw null;
      } finally {
      }
    } catch (IllegalStateException e) {
    }
  }

  // As in throwNullReachesHandler, the expected error is missing if the NullPointerException that
  // the `finally` block rethrows does not reach the handler.
  void throwNullFinallyReachesHandler() {
    @Nullable Object o = null;
    try {
      try {
        // :: error: [throwing.nullable]
        throw null;
      } finally {
      }
    } catch (NullPointerException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }
}
