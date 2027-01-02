// A @Unique reference leaks through a switch expression or a conditional expression that yields
// it.

import org.checkerframework.common.aliasing.qual.Unique;

public class SwitchAndConditionalLeak {
  static Object sink;

  static void take(Object o) {}

  void inSwitch(@Unique StringBuilder sb, int i) {
    sink =
        // :: error: [unique.leaked]
        switch (i) {
          default -> sb;
        };
  }

  void inConditional(@Unique StringBuilder sb, boolean b) {
    // :: error: [unique.leaked]
    sink = b ? sb : new StringBuilder();
  }

  void inConditionalBothBranches(@Unique StringBuilder sb, boolean b) {
    // :: error: [unique.leaked] :: error: [unique.leaked]
    sink = b ? sb : sb;
  }

  void inConditionalArgument(@Unique StringBuilder sb, boolean b) {
    // :: error: [unique.leaked]
    take(b ? sb : sb);
  }

  void inConditionalInArray(@Unique StringBuilder sb, boolean b) {
    // :: error: [unique.leaked]
    Object[] array = {b ? sb : sb};
  }

  void inSwitchArgument(@Unique StringBuilder sb, int i) {
    take(
        switch (i) {
          // :: error: [unique.leaked]
          default -> sb;
        });
  }

  void inParenthesizedConditionalArgument(@Unique StringBuilder sb, boolean b) {
    // :: error: [unique.leaked]
    take((b ? new StringBuilder() : sb));
  }

  void inSwitchWithOtherResult(@Unique StringBuilder sb, StringBuilder other, int i) {
    sink =
        // :: error: [unique.leaked]
        switch (i) {
          case 0 -> sb;
          default -> other;
        };
  }

  void inSwitchWithOtherResultArgument(@Unique StringBuilder sb, StringBuilder other, int i) {
    take(
        switch (i) {
          case 0 -> other;
          // :: error: [unique.leaked]
          default -> sb;
        });
  }

  void inConditionalWithOtherResultArgument(
      @Unique StringBuilder sb, StringBuilder other, boolean b) {
    // :: error: [unique.leaked]
    take(b ? other : sb);
  }

  void inSwitchYield(@Unique StringBuilder sb, StringBuilder other, int i) {
    take(
        switch (i) {
          case 0 -> {
            // :: error: [unique.leaked]
            yield sb;
          }
          default -> other;
        });
  }

  void inNestedConditionalArgument(
      @Unique StringBuilder sb, StringBuilder other, boolean b, boolean c) {
    // :: error: [unique.leaked]
    take(b ? (c ? other : sb) : other);
  }

  void inThrownConditional(@Unique RuntimeException e, boolean b) {
    // :: error: [unique.leaked]
    throw b ? new RuntimeException() : e;
  }

  @Unique static class UniqueData {}

  static UniqueData makeUniqueData() {
    return new UniqueData();
  }

  void parenthesizedFreshNotLeaked(boolean b) {
    take(b ? (new UniqueData()) : new Object());
    take(b ? new Object() : ((new UniqueData())));
    take(b ? (makeUniqueData()) : new Object());
  }

  void castFreshNotLeaked(boolean b) {
    take(b ? (UniqueData) new UniqueData() : new Object());
    take(b ? new Object() : (Object) (UniqueData) makeUniqueData());
    take((Object) new UniqueData());
  }

  void castExistingLeaked(UniqueData u, boolean b) {
    // :: error: [unique.leaked]
    take(b ? (UniqueData) u : new Object());
    // :: error: [unique.leaked]
    take((UniqueData) u);
  }

  void primitiveArrayNotLeaked(@Unique Integer n, Integer other, boolean b) {
    int[] a1 = new int[] {n};
    int[] a2 = {b ? n : other};
    int[] a3 = new int[] {b ? n : other};
  }

  void referenceArrayLeaked(@Unique Integer n) {
    // :: error: [unique.leaked]
    Integer[] a = new Integer[] {n};
  }

  static void takeInt(int i) {}

  void unboxedNotLeaked(@Unique Integer n, Integer other, boolean b, int i) {
    takeInt(n);
    takeInt(b ? n : 0);
    takeInt(b ? n : other);
    takeInt(
        switch (i) {
          case 0 -> n;
          default -> other;
        });
    int v = n;
    int x = b ? n : 0;
    int z = b ? n : other;
    int w =
        switch (i) {
          case 0 -> n;
          default -> other;
        };
    int y =
        switch (i) {
          case 0 -> n;
          default -> 0;
        };
    takeInt(
        switch (i) {
          case 0 -> n;
          default -> 0;
        });
  }

  void notLeaked(StringBuilder other, boolean b, int i) {
    take(b ? other : new StringBuilder());
    sink =
        switch (i) {
          case 0 -> other;
          default -> new StringBuilder();
        };
    sink = b ? new StringBuilder() : new StringBuilder();
    take(
        switch (i) {
          default -> new StringBuilder();
        });
  }
}
