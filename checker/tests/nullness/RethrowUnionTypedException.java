import java.io.FileNotFoundException;
import org.checkerframework.checker.nullness.qual.Nullable;

// Rethrowing a multi-catch exception parameter throws a value whose type is a union type.
public class RethrowUnionTypedException {

  static class MyRuntimeException extends RuntimeException {}

  void mightThrowFileNotFound() throws FileNotFoundException {}

  void mightThrowMyRuntimeException() throws MyRuntimeException {}

  void rethrowUnion() throws FileNotFoundException {
    @Nullable Object o = "";
    try {
      try {
        mightThrowFileNotFound();
        mightThrowMyRuntimeException();
      } catch (FileNotFoundException | MyRuntimeException ex) {
        o = null;
        throw ex;
      }
    } catch (FileNotFoundException ex) {
      // The catch clause is reachable from the throw statement, where o is null.
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  void rethrowUnionUnrelatedCatch() throws FileNotFoundException {
    @Nullable Object o = "";
    try {
      try {
        mightThrowFileNotFound();
        mightThrowMyRuntimeException();
      } catch (FileNotFoundException | MyRuntimeException ex) {
        o = null;
        throw ex;
      }
    } catch (IllegalStateException ex) {
      // Neither alternative of the union is related to IllegalStateException, so the catch clause
      // is not reachable from the throw statement.  It is reachable only from the method calls,
      // where o is non-null.
      o.toString();
    }
  }
}
