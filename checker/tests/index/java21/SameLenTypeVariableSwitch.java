// @below-java21-jdk-skip-test

// Test that the Index Checker does not crash on a switch whose selector's type is a type variable.

public class SameLenTypeVariableSwitch {

  static <T extends String> int notLastCase(T t) {
    return switch (t) {
      case String s when s.isEmpty() -> 1;
      default -> 0;
    };
  }

  static <T extends String> int lastCase(T t) {
    return switch (t) {
      case String s -> 1;
    };
  }
}
