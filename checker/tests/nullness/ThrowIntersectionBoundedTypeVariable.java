import java.io.FileNotFoundException;
import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// A thrown exception whose type is a type variable with an intersection bound, such as
// `E extends IOException & Marker`, might be an instance of a subclass of FileNotFoundException
// that implements Marker.  So a catch clause for FileNotFoundException can catch it.
public class ThrowIntersectionBoundedTypeVariable {

  interface Marker {}

  void mightThrowFileNotFound() throws FileNotFoundException {}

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

  <E extends IOException & Marker> void catchSupertypeOfClassBound(E e) {
    @Nullable Object o = "";
    try {
      o = null;
      throw e;
    } catch (Exception ex) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }
}
