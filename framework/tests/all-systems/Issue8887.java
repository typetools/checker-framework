// Test case for https://github.com/typetools/checker-framework/issues/8887

import java.util.List;
import java.util.function.Function;

class Issue8887 {
  static <F, T> List<T> transform(List<F> from, Function<F, T> f) {
    throw new Error();
  }

  static <C> void g(List<String> list) {}

  void m(List<Function<String, String>> rules) {
    g(transform(rules, rule -> rule.apply("")));
  }
}
