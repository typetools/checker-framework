// Test case for type argument inference of a generic method call that is the condition of a
// conditional expression, when the conditional expression is an argument of another generic method
// call.  The condition is not a result expression of the conditional expression, so the condition
// has no part in the inference of the outer call.

public class InferenceInConditionalCondition {

  static <T> void consume(T t) {}

  static <T> T id(T t) {
    return t;
  }

  static void condition(Boolean flag, String a, String b) {
    consume(id(flag) ? a : b);
  }

  static void parenthesizedCondition(Boolean flag, String a, String b) {
    consume((id(flag)) ? a : b);
  }
}
