// Throwing a null value throws a NullPointerException, which goes to the matching `catch` clause,
// even if the static type of the thrown expression is not NullPointerException.

import org.checkerframework.checker.nullness.qual.Nullable;

public class ThrowMayBeNull {

  String throwNullVariable(@Nullable IllegalStateException e) {
    @Nullable String s = null;
    try {
      s = "hello";
      // :: error: [throwing.nullable]
      throw e;
    } catch (IllegalStateException x) {
    } catch (NullPointerException x) {
      // Reachable, because `e` might be null.
      s = null;
    }
    // :: error: [return]
    return s;
  }

  String throwNullVariableInOuterTry(@Nullable IllegalStateException e) {
    @Nullable String s = null;
    try {
      try {
        s = "hello";
        // :: error: [throwing.nullable]
        throw e;
      } catch (IllegalStateException x) {
      }
    } catch (NullPointerException x) {
      // Reachable, because `e` might be null.
      s = null;
    }
    // :: error: [return]
    return s;
  }

  // Throwing a variable whose value is null throws a NullPointerException, even if the variable's
  // declared type is another exception type.  The exception propagates through the finally block.
  // The finally block cannot throw, so only the NullPointerException edge of `throw ex` reaches
  // the handler.
  void variableCaughtAfterFinally(java.io.@Nullable IOException ex) throws java.io.IOException {
    @Nullable Object o = "hello";
    int count = 0;
    try {
      try {
        o = null;
        // :: error: [throwing.nullable]
        throw ex;
      } finally {
        count = 1;
      }
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  static class MyException extends RuntimeException {
    String throwThis() {
      @Nullable String s = null;
      try {
        s = "hello";
        throw this;
      } catch (MyException x) {
      } catch (NullPointerException x) {
        // Unreachable, because `this` is never null.
        s = null;
      }
      return s;
    }
  }

  // A final or multi-catch exception parameter is never null, so rethrowing it cannot throw a
  // NullPointerException.
  String rethrowFinalCatchParameter(boolean b) {
    @Nullable String s = "hello";
    try {
      throw new IllegalStateException();
    } catch (final IllegalStateException e) {
      try {
        if (b) {
          throw e;
        }
      } catch (NullPointerException ignored) {
        // Unreachable, because `e` is never null.
        s = null;
      } catch (IllegalStateException ignored) {
      }
    }
    return s;
  }

  String rethrowMultiCatchParameter(boolean b) {
    @Nullable String s = "hello";
    try {
      if (b) {
        throw new IllegalStateException();
      } else {
        throw new IllegalArgumentException();
      }
    } catch (IllegalStateException | IllegalArgumentException e) {
      try {
        if (b) {
          throw e;
        }
      } catch (NullPointerException ignored) {
        // Unreachable, because `e` is never null.
        s = null;
      } catch (RuntimeException ignored) {
      }
    }
    return s;
  }

  String rethrowMutableCatchParameter(boolean b) {
    @Nullable String s = "hello";
    try {
      throw new IllegalStateException();
    } catch (IllegalStateException e) {
      try {
        if (b) {
          throw e;
        }
      } catch (NullPointerException ignored) {
        // Reachable, because `e` is not final, so it might have been assigned null.
        s = null;
      } catch (IllegalStateException ignored) {
      }
    }
    // :: error: [return]
    return s;
  }
}
