// Test case for https://github.com/typetools/checker-framework/issues/8887

import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

class Issue8887 {
  static <F, T> List<T> transform(List<F> from, Function<F, T> f) {
    throw new Error();
  }

  static <F, T> Iterator<T> transform(Iterator<F> from, Function<F, T> f) {
    throw new Error();
  }

  static <C> C minimum(Iterator<String> it, Function<String, C> objective) {
    throw new Error();
  }

  static class Box<F, T> {
    Box(List<F> from, Function<F, T> f) {}
  }

  static <C> void g(List<String> list) {}

  static <C> void gIterator(Iterator<String> it) {}

  static <C> void gBox(Box<Function<String, String>, String> box) {}

  static <C> void gSupplier(Supplier<List<String>> s) {}

  static <C> void gFunction(Function<C, List<String>> f) {}

  static <C> void gArgAndFunction(C c, Function<C, List<String>> f) {}

  static <C> void gNestedSupplier(Supplier<Supplier<List<String>>> s) {}

  void argument(List<Function<String, String>> rules) {
    g(transform(rules, rule -> rule.apply("")));
  }

  void parenthesizedArgument(List<Function<String, String>> rules) {
    g((transform(rules, rule -> rule.apply(""))));
  }

  void iteratorArgument(List<Function<String, String>> rules) {
    gIterator(transform(rules.iterator(), rule -> rule.apply("")));
  }

  void newClassArgument(List<Function<String, String>> rules) {
    gBox(new Box<>(rules, rule -> rule.apply("")));
  }

  Object minimizeBy(Function<String, Integer> objective, List<Function<String, String>> rules) {
    return minimum(transform(rules.iterator(), rule -> rule.apply("")), objective);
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
