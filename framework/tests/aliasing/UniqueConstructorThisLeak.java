// A @Unique constructor leaks "this" through parentheses, a switch expression, or a conditional
// expression.

import org.checkerframework.common.aliasing.qual.*;

public class UniqueConstructorThisLeak {
  static Object sink;

  static void take(Object o) {}

  static void notLeaked(@NonLeaked Object o) {}

  public @Unique UniqueConstructorThisLeak(boolean b) {
    // :: error: [unique.leaked]
    sink = (this);
  }

  public @Unique UniqueConstructorThisLeak(boolean b, int i) {
    // :: error: [unique.leaked]
    sink = b ? this : null;
  }

  public @Unique UniqueConstructorThisLeak(boolean b, long l) {
    // :: error: [unique.leaked]
    sink = (b ? this : null);
  }

  public @Unique UniqueConstructorThisLeak(int i) {
    sink =
        // :: error: [unique.leaked]
        switch (i) {
          case 0 -> null;
          default -> this;
        };
  }

  public @Unique UniqueConstructorThisLeak(int i, boolean b) {
    // :: error: [unique.leaked]
    take((this));
  }

  public @Unique UniqueConstructorThisLeak(long l, boolean b) {
    // :: error: [unique.leaked]
    take(b ? null : this);
  }

  public @Unique UniqueConstructorThisLeak(long l, int i) {
    // :: error: [unique.leaked]
    take(
        switch (i) {
          case 0 -> {
            yield this;
          }
          default -> null;
        });
  }

  public @Unique UniqueConstructorThisLeak(String s, boolean b, int i) {
    notLeaked((this));
    notLeaked(b ? this : null);
    notLeaked(
        switch (i) {
          default -> this;
        });
  }

  static void takeVarargs(Object... values) {}

  public @Unique UniqueConstructorThisLeak(boolean b, String s) {
    // :: error: [unique.leaked]
    takeVarargs(null, b ? this : null);
    // :: error: [unique.leaked]
    takeVarargs(null, null, this);
    takeVarargs();
  }

  static void notLeakedVarargs(@NonLeaked Object... values) {}

  public @Unique UniqueConstructorThisLeak(String s, boolean b, long l) {
    notLeakedVarargs(b ? this : null);
    notLeakedVarargs(null, this);
  }

  // Not a @Unique constructor, so no leak.
  public UniqueConstructorThisLeak(String s, int i) {
    sink = (this);
    take(i == 0 ? this : null);
  }
}
