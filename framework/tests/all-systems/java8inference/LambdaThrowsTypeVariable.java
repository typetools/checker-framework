// Test case for a lambda that calls a method or constructor whose `throws` clause is a type
// variable.  The exception that the lambda can throw is the type argument, not the type variable.

import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.SQLException;

public class LambdaThrowsTypeVariable {

  interface Thrower<E extends Exception> {
    void run() throws E;
  }

  static class ThrowingConstructor {
    <X extends Exception> ThrowingConstructor(Class<X> c) throws X {}
  }

  static <E extends IOException> void call(Thrower<E> thrower) {}

  static <E extends SQLException> void callSql(Thrower<E> thrower) {}

  static <X extends Exception> void mightThrow(Class<X> c) throws X {}

  // The type argument of `mightThrow` is an unchecked exception, so the lambda implies no lower
  // bound on `E`.
  static void uncheckedTypeArgument() {
    call(() -> mightThrow(RuntimeException.class));
  }

  static void uncheckedConstructorTypeArgument() {
    call(() -> {
      new ThrowingConstructor(RuntimeException.class);
    });
  }

  // The type argument comes from the type of the receiver.
  static void uncheckedReceiverTypeArgument(Thrower<RuntimeException> thrower) {
    call(() -> thrower.run());
  }

  // Only the checked type argument implies a lower bound on `E`.
  static void checkedAndUncheckedTypeArguments() {
    call(() -> {
      mightThrow(RuntimeException.class);
      mightThrow(FileNotFoundException.class);
    });
  }

  // The `catch` clause catches the type argument, `IOException`, although it does not catch every
  // exception that is within the bound of the type variable.  So the lambda implies no lower bound
  // on `E`.
  static void caughtTypeArgument() {
    callSql(() -> {
      try {
        mightThrow(IOException.class);
      } catch (IOException e) {
        // Do nothing.
      }
    });
  }
}
