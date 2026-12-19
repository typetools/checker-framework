// Unboxing a @Unique Boolean does not leak it, so the local keeps its refined @Unique qualifier.

import org.checkerframework.common.aliasing.qual.NonLeaked;
import org.checkerframework.common.aliasing.qual.Unique;

abstract class UnboxingKeepsUnique {
  abstract @Unique Boolean fresh();

  abstract void takeUnique(@NonLeaked @Unique Boolean b);

  void leftOperandOfAnd(boolean flag) {
    Boolean b = fresh();
    if (b && flag) {}
    takeUnique(b);
  }

  void leftOperandOfOr(boolean flag) {
    Boolean b = fresh();
    if (b || flag) {}
    takeUnique(b);
  }

  void condition() {
    Boolean b = fresh();
    if (b) {}
    takeUnique(b);
  }

  void explicitUnboxing() {
    Boolean b = fresh();
    boolean unboxed = b.booleanValue();
    takeUnique(b);
  }

  abstract void leak(Boolean b);

  void leaked() {
    Boolean b = fresh();
    leak(b);
    // :: error: [argument]
    takeUnique(b);
  }
}
