// A finally block rethrows each type of exception that reaches it.  A multi-catch parameter has a
// union type, such as `ExceptionA | ExceptionB`, whose least upper bound is `Exception`.  If a
// rethrow of the multi-catch parameter and an invocation that throws `Exception` both reach the
// finally block, the copy of the finally block for `Exception` must rethrow `Exception`, not the
// union type, so that a catch block for another subclass of `Exception` is reachable.

import org.checkerframework.checker.nullness.qual.Nullable;

public class TryFinallyMultiCatchRethrow {

  static class ExceptionA extends Exception {}

  static class ExceptionB extends Exception {}

  static class ExceptionC extends Exception {}

  static void throwsA() throws ExceptionA {}

  static void throwsException() throws Exception {}

  void unionThenException(boolean b) {
    @Nullable Object x = "";
    try {
      try {
        if (b) {
          try {
            throwsA();
            throw new ExceptionB();
          } catch (ExceptionA | ExceptionB e) {
            throw e;
          }
        }
        throwsException();
      } finally {
      }
    } catch (ExceptionC c) {
      // Reachable:  throwsException() might throw an ExceptionC.
      x = null;
    } catch (Exception e) {
    }
    // :: error: (dereference.of.nullable)
    x.toString();
  }
}
