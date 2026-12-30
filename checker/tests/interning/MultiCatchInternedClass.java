// The type of an exception parameter defaults to the top qualifier, even if the exception's class
// is declared as @Interned.  That is true for each alternative of a multi-catch parameter, too.

import java.util.List;
import org.checkerframework.checker.interning.qual.Interned;

public class MultiCatchInternedClass {

  static class E extends RuntimeException {}

  static class F extends RuntimeException {}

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

  void explicitAnnotationOnSecondAlternative(Runnable r) {
    try {
      r.run();
      // :: error: [exception.parameter]
    } catch (E | @Interned F e) {
    }
  }

  void explicitAnnotationOnSecondAlternativeInterned(Runnable r) {
    try {
      r.run();
      // :: error: [exception.parameter]
    } catch (InternedE1 | @Interned InternedE2 e) {
    }
  }

  abstract static class NestedUnion {
    abstract <T> List<T> list(T t);

    // The qualifier of a type argument is checked against the declaration of its class, even if the
    // type argument is inferred from an exception parameter.

    void singleType(Runnable r) {
      try {
        r.run();
      } catch (InternedE1 e) {
        // :: error: [annotations.on.use]
        Object o = list(e);
      }
    }

    void unionType(Runnable r) {
      try {
        r.run();
      } catch (InternedE1 | E e) {
        // :: error: [annotations.on.use]
        Object o = list(e);
      }
    }
  }
}
