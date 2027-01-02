import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;

// With -AinvocationPreservesArgumentNullness=false, as without the option, the receiver of an
// invocation is not non-null after the invocation if the invoked method or an argument might make
// the receiver expression null.
public class InvocationPreservesArgumentNullnessFalse {

  static class Holder {
    void unannotated() {}

    void unannotatedOrThrow() throws IOException {}

    // Side-effect-free, so that only the argument might make the receiver expression null.
    @SideEffectFree
    void takeOrThrow(int i) throws IOException {}
  }

  @Nullable Holder f;

  int clearF() {
    f = null;
    return 0;
  }

  void arbitrarySideEffects() {
    // :: error: (dereference.of.nullable)
    f.unannotated();
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void arbitrarySideEffectsInHandler() {
    try {
      // :: error: (dereference.of.nullable)
      f.unannotatedOrThrow();
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  // clearF() might make `f` null after `f` is evaluated, so the handler may not assume that `f` is
  // non-null.
  void arbitrarySideEffectsArgumentInHandler(Holder nonNull) {
    f = nonNull;
    try {
      f.takeOrThrow(clearF());
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  // A local variable receiver is non-null after the invocation.
  void localReceiver(@Nullable Holder h) {
    // :: error: (dereference.of.nullable)
    h.unannotated();
    h.toString();
  }
}
