// The type of an exception parameter defaults to the top qualifier, even if the exception's class
// is declared as @Interned.  That is true for each alternative of a multi-catch parameter, too.

import org.checkerframework.checker.interning.qual.Interned;

public class MultiCatchInternedClass {

  static class E extends RuntimeException {}

  static @Interned class InternedE1 extends RuntimeException {}

  static @Interned class InternedE2 extends RuntimeException {}

  void singleType(Runnable r) {
    try {
      r.run();
    } catch (InternedE1 e) {
    }
  }

  void allAlternativesInterned(Runnable r) {
    try {
      r.run();
    } catch (InternedE1 | InternedE2 e) {
    }
  }

  void oneAlternativeInterned(Runnable r) {
    try {
      r.run();
    } catch (InternedE1 | E e) {
    }
  }

  void explicitAnnotation(Runnable r) {
    try {
      r.run();
      // :: error: [exception.parameter]
    } catch (@Interned E e) {
    }
  }
}
