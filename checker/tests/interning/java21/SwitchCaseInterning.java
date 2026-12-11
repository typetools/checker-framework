import org.checkerframework.checker.interning.qual.Interned;

// @below-java21-jdk-skip-test

// A switch compares its selector to a case constant by value (or, for a String, by equals()), not
// by reference identity.  Therefore, a case constant does not refine the selector to @Interned.
public class SwitchCaseInterning {

  boolean boxed(Integer i, @Interned Integer other) {
    switch (i) {
      case 1000 -> {
        // :: error: (not.interned)
        return i == other;
      }
      default -> {
        return false;
      }
    }
  }

  boolean boxedCaseNull(Integer i, @Interned Integer other) {
    switch (i) {
      case null -> {
        return false;
      }
      case 1000 -> {
        // :: error: (not.interned)
        return i == other;
      }
      default -> {
        return false;
      }
    }
  }

  // In a `case null` case, the selector is the null reference, which is interned.
  void stringCaseNull(String s) {
    switch (s) {
      case null -> {
        @Interned String x = s;
      }
      default -> {}
    }
  }

  void boxedCaseNullInterned(Integer i) {
    switch (i) {
      case null -> {
        @Interned Integer x = i;
      }
      default -> {}
    }
  }

  boolean string(String s, @Interned String other) {
    switch (s) {
      case "a" -> {
        // :: error: (not.interned)
        return s == other;
      }
      default -> {
        return false;
      }
    }
  }

  boolean stringMultipleConstants(String s, @Interned String other) {
    switch (s) {
      case "a", "b" -> {
        // :: error: (not.interned)
        return s == other;
      }
      default -> {
        return false;
      }
    }
  }

  boolean boxedInteger(Integer i, @Interned Integer other) {
    switch (i) {
      case 1 -> {
        // :: error: (not.interned)
        return i == other;
      }
      default -> {
        return false;
      }
    }
  }

  sealed interface I permits E {}

  enum E implements I {
    A,
    B
  }

  // An enum constant matches only the selector that is the same object, so it refines the selector.
  void enumConstant(I i) {
    switch (i) {
      case E.A -> {
        @Interned I x = i;
      }
      default -> {}
    }
  }
}
