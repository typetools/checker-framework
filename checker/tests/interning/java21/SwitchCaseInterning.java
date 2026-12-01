import org.checkerframework.checker.interning.qual.Interned;

// @below-java21-jdk-skip-test

// A switch compares its selector to a case constant by value (or, for a String, by equals()), not
// by reference identity.  Therefore, a case constant does not refine the selector to @Interned.
public class SwitchCaseInterning {

  // In a `case null` case, the selector is the null reference, which is interned.
  void stringCaseNull(String s) {
    switch (s) {
      case null -> {
        @Interned String x = s;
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
}
