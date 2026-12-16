import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvocationPreservesArgumentNullness, the receiver and the arguments passed to non-null
// parameters of an invocation are non-null after the invocation, even if the invoked method is not
// side-effect-free.  Without the option, the checker also reports each `f.toString()`.
public class InvocationPreservesArgumentNullness {

  @Nullable InvocationPreservesArgumentNullness f;

  void sideEffect() {}

  void take(Object o) {}

  void receiverRemainsNonNull() {
    // :: error: (dereference.of.nullable)
    f.sideEffect();
    f.toString();
  }

  void argumentRemainsNonNull() {
    // :: error: (argument)
    take(f);
    f.toString();
  }
}
