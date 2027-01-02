import org.checkerframework.checker.interning.qual.Interned;

// @below-java21-jdk-skip-test

// A guard with a side effect precedes a case whose selector expression is a literal.  The literal
// still denotes the value that the switch tests, so the binding variable keeps its qualifier.
public class SwitchGuardLiteralSelector {

  static boolean guard() {
    return false;
  }

  static void requireInterned(@Interned String s) {}

  static void literalSelector() {
    switch ("x") {
      case String first when guard() -> {}
      case String last -> requireInterned(last);
    }
  }

  static void parenthesizedLiteralSelector() {
    switch (("x")) {
      case String first when guard() -> {}
      case String last -> requireInterned(last);
    }
  }
}
