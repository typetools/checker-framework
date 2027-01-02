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

  void take2(@Nullable Object o1, @Nullable Object o2) {}

  void takeNonNull(Object o1, @Nullable Object o2) {}

  void takeVarargs(Object... args) {}

  void takeNullableVarargs(@Nullable Object... args) {}

  void takeVarargsNullableArray(Object @Nullable ... args) {}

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

  // A receiver or argument that is non-null before the invocation is also non-null if the
  // invocation throws an exception.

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

  void varargsRemainNonNullInCatch(Object x) {
    if (f != null) {
      try {
        takeVarargs(x, f);
      } catch (RuntimeException e) {
        f.toString();
      }
    }
  }

  // The array is nullable, but each of its elements is non-null.
  void varargsNullableArrayRemainNonNullInCatch(Object x) {
    if (f != null) {
      try {
        takeVarargsNullableArray(x, f);
      } catch (RuntimeException e) {
        f.toString();
      }
    }
  }

  // The option applies only to an argument that is passed to a non-null parameter.
  void nullableVarargsInCatch() {
    if (f != null) {
      try {
        takeNullableVarargs(f);
      } catch (RuntimeException e) {
        // :: error: (dereference.of.nullable)
        f.toString();
      }
    }
  }

  void varargReassignedByLaterArgument(Object x) {
    @Nullable Object local = x;
    try {
      // :: error: (argument)
      takeVarargs(local, local = null);
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      local.toString();
    }
  }

  // The option is about side effects of the invoked method, not about assignments in arguments.

  void receiverReassignedByArgument(InvocationPreservesArgumentNullness x) {
    @Nullable InvocationPreservesArgumentNullness local = x;
    try {
      local.take2(this, local = null);
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      local.toString();
    }
  }

  void argumentReassignedByLaterArgument(Object x) {
    @Nullable Object local = x;
    try {
      takeNonNull(local, local = null);
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      local.toString();
    }
  }

  void argumentReassignedByLaterArgumentNormalReturn(Object x) {
    @Nullable Object local = x;
    takeNonNull(local, local = null);
    // :: error: (dereference.of.nullable)
    local.toString();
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
