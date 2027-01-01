// Test case for https://github.com/typetools/checker-framework/issues/8674 .
// The right operand of a compound assignment has no target type, because it is an operand of a
// binary operator: `E1 op= E2` means `E1 = (T) ((E1) op (E2))` (JLS 15.26.2).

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
