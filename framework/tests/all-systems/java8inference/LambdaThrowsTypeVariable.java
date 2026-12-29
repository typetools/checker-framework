// Test case for a lambda that calls a method or constructor whose `throws` clause is a type
// variable.  The exception that the lambda can throw is the type argument, not the type variable.

import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.SQLException;

public class LambdaThrowsTypeVariable {

  interface Thrower<E extends Exception> {
    void run() throws E;
  }

  interface ThrowingSupplier<T, E extends Exception> {
    T get() throws E;
  }

  static class ThrowingConstructor {
    <X extends Exception> ThrowingConstructor(Class<X> c) throws X {}
  }

  static <E extends IOException> void call(Thrower<E> thrower) {}

  static <E extends SQLException> void callSql(Thrower<E> thrower) {}

  static <T, E extends IOException> void callSupplier(ThrowingSupplier<T, E> supplier) {}

  static <X extends Exception> void mightThrow(Class<X> c) throws X {}

  static <X extends Exception> String mightThrowString(Class<X> c) throws X {
    return "";
  }

  // The type argument of `mightThrow` is an unchecked exception, so the lambda implies no lower
  // bound on `E`.
  static void uncheckedTypeArgument() {
    call(() -> mightThrow(RuntimeException.class));
  }

  // The type argument is a checked exception that is within the bound of `E`, but the bound of the
  // type variable `X` is not.
  static void checkedTypeArgument() {
    call(() -> mightThrow(FileNotFoundException.class));
  }

  static void returnedUncheckedTypeArgument() {
    callSupplier(() -> mightThrowString(RuntimeException.class));
  }

  static void returnedCheckedTypeArgument() {
    callSupplier(() -> {
      return mightThrowString(FileNotFoundException.class);
    });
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

  // For an anonymous class, javac rewrites the `throws` clause of the synthetic constructor.  The
  // rewritten clause can have a different order and a different length than that of the superclass
  // constructor.

  static class ThrowingConstructor2 {
    <X extends Exception> ThrowingConstructor2(Class<X> c) throws X, IOException {}
  }

  static class ThrowingConstructorUnchecked {
    <X extends Exception> ThrowingConstructorUnchecked(Class<X> c)
        throws IllegalArgumentException, X {}
  }

  static class ThrowingConstructorSubsumed {
    ThrowingConstructorSubsumed() throws FileNotFoundException, IOException {}
  }

  static void anonymousClassCaughtException() {
    callSql(() -> {
      try {
        new ThrowingConstructor2(SQLException.class) {};
      } catch (IOException e) {
        // Do nothing.
      }
    });
  }

  static void anonymousClassUncheckedException() {
    call(() -> {
      new ThrowingConstructorUnchecked(FileNotFoundException.class) {};
    });
  }

  static void anonymousClassSubsumedException() {
    call(() -> {
      new ThrowingConstructorSubsumed() {};
    });
  }
}
