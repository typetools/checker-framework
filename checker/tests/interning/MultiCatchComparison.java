// A comparison whose operand has a union type (the type of a multi-catch parameter) is permitted
// only if every alternative of the union is an @Interned class.

import org.checkerframework.checker.interning.qual.Interned;

public class MultiCatchComparison {

  static class E1 extends RuntimeException {}

  static class E2 extends RuntimeException {}

  static @Interned class InternedE1 extends RuntimeException {}

  static @Interned class InternedE2 extends RuntimeException {}

  interface J {}

  boolean notAllInterned(Runnable r, J j) {
    try {
      r.run();
    } catch (E1 | E2 e) {
      // :: error: [not.interned] :: error: [not.interned]
      return e == j;
    }
    return false;
  }

  boolean oneInterned(Runnable r, J j) {
    try {
      r.run();
    } catch (InternedE1 | E2 e) {
      // :: error: [not.interned] :: error: [not.interned]
      return e == j;
    }
    return false;
  }

  boolean allInterned(Runnable r, J j) {
    try {
      r.run();
    } catch (InternedE1 | InternedE2 e) {
      return e == j;
    }
    return false;
  }
}
