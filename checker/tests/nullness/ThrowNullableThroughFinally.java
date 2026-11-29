import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// If the operand of a throw statement is null, the statement throws a NullPointerException, which
// a finally block rethrows to a handler for NullPointerException.
public class ThrowNullableThroughFinally {

  void throwNullable(@Nullable IOException ex) {
    @Nullable Object o = null;
    try {
      try {
        // :: error: (throwing.nullable)
        throw ex;
      } finally {
      }
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    } catch (IOException e) {
    }
  }
}
