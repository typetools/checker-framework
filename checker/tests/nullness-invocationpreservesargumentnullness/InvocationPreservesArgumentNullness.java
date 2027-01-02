import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvocationPreservesArgumentNullness, the receiver and the arguments passed to non-null
// parameters of an invocation are non-null after the invocation, even if the invoked method is not
// side-effect-free or an argument might make the receiver expression null.  Without the option,
// the checker also reports each `f.toString()`.
public class InvocationPreservesArgumentNullness {

  @Nullable InvocationPreservesArgumentNullness f;

  void sideEffect() {}

  void sideEffectOrThrow() throws IOException {}

  void take(Object o) {}

  void takeInt(int i) {}

  int clearF() {
    f = null;
    return 0;
  }

  void receiverRemainsNonNull() {
    // :: error: (dereference.of.nullable)
    f.sideEffect();
    f.toString();
  }

  void receiverRemainsNonNullInHandler() {
    try {
      // :: error: (dereference.of.nullable)
      f.sideEffectOrThrow();
    } catch (IOException e) {
      f.toString();
    }
  }

  void receiverRemainsNonNullAfterArgumentClearsIt() {
    // :: error: (dereference.of.nullable)
    f.takeInt(clearF());
    f.toString();
  }

  void argumentRemainsNonNull() {
    // :: error: (argument)
    take(f);
    f.toString();
  }
}
