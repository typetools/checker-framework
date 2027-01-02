// Test that the Resource Leak Checker does not check a handler that only ignored exceptional edges
// reach.  The dataflow analysis propagates no store to such a handler, so checking the handler's
// code would use unrefined types.

import java.io.Closeable;
import java.io.IOException;
import org.checkerframework.checker.calledmethods.qual.CalledMethods;
import org.checkerframework.checker.mustcall.qual.Owning;

class TryWithResourcesIgnoredHandler {

  static void needsClosed(@CalledMethods("close") Closeable c) {}

  static void work() throws IOException {}

  // An IllegalArgumentException edge leads to the handler, because `close()` might throw the
  // primary exception itself.  The Resource Leak Checker ignores that edge.
  void ignoredHandler(@Owning Closeable resource, Closeable other) throws IOException {
    try (Closeable r = resource) {
      work();
    } catch (RuntimeException e) {
      other.close();
      needsClosed(other);
    }
  }

  // The handler is reachable via IOException edges, which are not ignored.
  void reachableHandler(@Owning Closeable resource, Closeable other) throws IOException {
    try (Closeable r = resource) {
      work();
    } catch (IOException e) {
      // :: error: (argument)
      needsClosed(other);
      other.close();
      needsClosed(other);
    }
  }
}
