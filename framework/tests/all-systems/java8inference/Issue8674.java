// Test case for https://github.com/typetools/checker-framework/issues/8674 .
// The right operand of a compound assignment has no target type, because a compound assignment is
// not an assignment context (JLS 5.2).

import java.util.List;

public class Issue8674 {

  static <T> T id(T t) {
    return t;
  }

  static String listOperand(String s) {
    s += List.of();
    return s;
  }

  static String integerOperand(String s) {
    s += id(5);
    return s;
  }
}
