// If a resource type inherits several equally specific abstract close() methods, then the implicit
// close() call of a try-with-resources statement throws only the checked exceptions that all of
// them may throw.  Here, it throws no IOException, so the catch block is reachable only from
// throwsIO(), where `o` is non-null.

import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

public class TryWithResourcesMergedClose {

  interface ThrowsIO extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  interface ThrowsNothing extends AutoCloseable {
    @Override
    void close();
  }

  interface ThrowsIOFirst extends ThrowsIO, ThrowsNothing {}

  interface ThrowsNothingFirst extends ThrowsNothing, ThrowsIO {}

  static void throwsIO() throws IOException {}

  void throwsIOFirst(ThrowsIOFirst r) {
    @Nullable Object o = "";
    try (ThrowsIOFirst res = r) {
      throwsIO();
      o = null;
    } catch (IOException e) {
      o.toString();
    }
  }

  void throwsNothingFirst(ThrowsNothingFirst r) {
    @Nullable Object o = "";
    try (ThrowsNothingFirst res = r) {
      throwsIO();
      o = null;
    } catch (IOException e) {
      o.toString();
    }
  }

  interface ThrowsException extends AutoCloseable {
    @Override
    void close() throws Exception;
  }

  interface ThrowsIOAndException extends ThrowsIO, ThrowsException {}

  // Both close() methods permit IOException, so the implicit close() call may throw it.
  void bothThrowIO(ThrowsIOAndException r) {
    @Nullable Object o = "";
    try (ThrowsIOAndException res = r) {
      throwsIO();
      o = null;
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }
}
