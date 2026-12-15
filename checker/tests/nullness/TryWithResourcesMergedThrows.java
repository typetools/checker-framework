// When the type of a resource inherits several `close()` methods, none of which overrides
// another, the implicit `close()` call may throw only the checked exceptions that every one of
// them permits.

import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

public class TryWithResourcesMergedThrows {
  abstract static class NoThrows {
    public abstract void close();
  }

  interface ThrowsIOException extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  abstract static class Both extends NoThrows implements ThrowsIOException {}

  void noCheckedException(Both b) {
    @Nullable Object o = null;
    try (Both r = b) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because close() throws no checked exception.
      o.toString();
    }
  }

  void checkedException(ThrowsIOException t) throws Exception {
    @Nullable Object o = null;
    try (ThrowsIOException r = t) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }
}
