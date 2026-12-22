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

  // The receiver and the arguments are also non-null if the invocation throws an exception.

  void receiverRemainsNonNullInCatch() {
    if (f != null) {
      try {
        f.sideEffect();
      } catch (RuntimeException e) {
        f.toString();
      }
    }
  }

  void argumentRemainsNonNullInCatch() {
    if (f != null) {
      try {
        take(f);
      } catch (RuntimeException e) {
        f.toString();
      }
    }
  }

  void argumentRemainsNonNullInFinally() {
    if (f != null) {
      try {
        take(f);
      } finally {
        f.toString();
      }
    }
  }

  // The option does not affect an expression that is neither the receiver nor an argument.
  void otherFieldInCatch() {
    if (f != null) {
      try {
        sideEffect();
      } catch (RuntimeException e) {
        // :: error: (dereference.of.nullable)
        f.toString();
      }
    }
  }
}
