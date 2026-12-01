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

  // The code after the try statement is reachable only through the NullPointerException handler,
  // where `o` is non-null.  If the handler were unreachable, `o` would have its declared type.
  void throwNullReachesHandler() {
    @Nullable Object o = null;
    try {
      // :: error: [throwing.nullable]
      throw null;
    } catch (NullPointerException e) {
      o = "";
    }
    o.toString();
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
}
