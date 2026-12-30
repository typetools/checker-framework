// A lambda expression that captures a blank final local variable that is assigned on two branches
// must use the least upper bound of the values of the two assignments, not the value of whichever
// assignment the analysis visited last.

import org.checkerframework.checker.nullness.qual.Nullable;

public class BlankFinalCapturedInLambda {

  void nonNullOnThenBranch(boolean b) {
    final @Nullable Object o;
    if (b) {
      o = new Object();
    } else {
      o = null;
    }
    Runnable r =
        () -> {
          // :: error: [dereference.of.nullable]
          o.toString();
        };
  }

  void nonNullOnElseBranch(boolean b) {
    final @Nullable Object o;
    if (b) {
      o = null;
    } else {
      o = new Object();
    }
    Runnable r =
        () -> {
          // :: error: [dereference.of.nullable]
          o.toString();
        };
  }

  void nonNullOnBothBranches(boolean b) {
    final @Nullable Object o;
    if (b) {
      o = new Object();
    } else {
      o = "";
    }
    Runnable r =
        () -> {
          o.toString();
        };
  }
}
