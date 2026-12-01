import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvocationPreservesArgumentNullness, the checker unsoundly assumes that the receiver of an
// invocation is non-null after the invocation, even if the invoked method or an argument might
// make the receiver expression null.
public class InvocationPreservesArgumentNullness {

  static class Holder {
    void unannotated() {}

    void unannotatedOrThrow() throws IOException {}

    void take(int i) {}
  }

  @Nullable Holder f;

  int clearF() {
    f = null;
    return 0;
  }

  void arbitrarySideEffects() {
    // :: error: (dereference.of.nullable)
    f.unannotated();
    f.toString();
  }

  void arbitrarySideEffectsInHandler() {
    try {
      // :: error: (dereference.of.nullable)
      f.unannotatedOrThrow();
    } catch (IOException e) {
      f.toString();
    }
  }

  void arbitrarySideEffectsArgument() {
    // :: error: (dereference.of.nullable)
    f.take(clearF());
    f.toString();
  }
}
