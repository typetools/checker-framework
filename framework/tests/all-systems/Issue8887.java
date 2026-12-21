// Test case for https://github.com/typetools/checker-framework/issues/8887

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

class Issue8887 {
  static <F, T> List<T> transform(List<F> from, Function<F, T> f) {
    throw new Error();
  }

  static <C> void g(List<String> list) {}

  static <C> void gSupplier(Supplier<List<String>> s) {}

  static <C> void gFunction(Function<C, List<String>> f) {}

  static <C> void gArgAndFunction(C c, Function<C, List<String>> f) {}

  static <C> void gNestedSupplier(Supplier<Supplier<List<String>>> s) {}

  void argument(List<Function<String, String>> rules) {
    g(transform(rules, rule -> rule.apply("")));
  }

  void conditionalArgument(boolean b, List<Function<String, String>> rules) {
    g(b ? transform(rules, rule -> rule.apply("")) : transform(rules, rule -> rule.apply("")));
  }

  void lambdaBody(List<Function<String, String>> rules) {
    gSupplier(() -> transform(rules, rule -> rule.apply("")));
  }

  void implicitlyTypedLambdaBody(List<Function<String, String>> rules) {
    gFunction(x -> transform(rules, rule -> rule.apply("")));
  }

  void deferredLambdaBody(List<Function<String, String>> rules) {
    gArgAndFunction("", x -> transform(rules, rule -> rule.apply("")));
  }

  void nestedLambdaBody(List<Function<String, String>> rules) {
    gNestedSupplier(() -> () -> transform(rules, rule -> rule.apply("")));
  }
}
