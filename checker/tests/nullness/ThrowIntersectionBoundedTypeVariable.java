import java.io.FileNotFoundException;
import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// A thrown exception whose type is a type variable with an intersection bound, such as
// `E extends IOException & Marker`, might be an instance of a subclass of FileNotFoundException
// that implements Marker.  So a catch clause for FileNotFoundException can catch it.
public class ThrowIntersectionBoundedTypeVariable {

  interface Marker {}

  static class MarkerRuntimeException extends RuntimeException implements Marker {}

  interface Box<F extends Exception, E extends F> {
    E get();
  }

  void mightThrowFileNotFound() throws FileNotFoundException {}

  void mightThrowMarkerRuntimeException() throws MarkerRuntimeException {}

  <E extends IOException & Marker> void catchSubclassOfClassBound(E e, boolean b)
      throws IOException {
    @Nullable Object o = "";
    try {
      if (b) {
        o = null;
        throw e;
      }
      mightThrowFileNotFound();
    } catch (FileNotFoundException ex) {
      // The catch clause is reachable from the throw statement, where o is null.
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  // The type of `box.get()` is a captured type variable whose upper bound is `F & Marker`.  The
  // first bound of that intersection is the type variable F, whose upper bound is Exception.
  <F extends Exception> void catchSubclassOfTypeVariableBound(
      Box<F, ? extends Marker> box, boolean b) throws Exception {
    @Nullable Object o = "";
    try {
      if (b) {
        o = null;
        throw box.get();
      }
      mightThrowFileNotFound();
    } catch (FileNotFoundException ex) {
      // The catch clause is reachable from the throw statement, where o is null.
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  <E extends IOException & Marker> void catchClassUnrelatedToClassBound(E e, boolean b)
      throws IOException {
    @Nullable Object o = "";
    try {
      if (b) {
        o = null;
        throw e;
      }
      mightThrowMarkerRuntimeException();
    } catch (MarkerRuntimeException ex) {
      // A MarkerRuntimeException is not an IOException, so the catch clause is not reachable from
      // the throw statement.  It is reachable only from the method call, where o is non-null.
      o.toString();
    }
  }
}
