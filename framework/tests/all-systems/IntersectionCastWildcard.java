// A lambda or a method reference whose target is an intersection type that has a bound with a
// wildcard type argument.  javac uses the non-wildcard parameterization of the bound (JLS 9.9).

import java.io.Serializable;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

public class IntersectionCastWildcard {

  interface NumberSupplier<T extends Number> {
    T get();
  }

  static String m() {
    return "";
  }

  static void take(Object o) {}

  // Generic, so that a method reference to it is compatible with a raw functional interface, whose
  // parameter type has the top qualifier in every type system.
  static <T> void takeAny(T t) {}

  static <T> T identity(T t) {
    return t;
  }

  void methodReferences() {
    Object o1 = (Serializable & Supplier<? extends String>) IntersectionCastWildcard::m;
    Object o2 = (Supplier<? extends CharSequence> & Serializable) IntersectionCastWildcard::m;
    Object o3 = (Serializable & Consumer<? super String>) IntersectionCastWildcard::take;
    Object o4 = (Serializable & Function<? super String, ? extends Object>) String::length;
    Object o5 = (Serializable & Supplier<? extends String>) (IntersectionCastWildcard::m);
  }

  void lambdas() {
    Object o1 = (Serializable & Supplier<? extends String>) () -> "";
    Object o2 = (Serializable & Consumer<? super String>) s -> s.length();
    Object o3 = (Serializable & Function<? super String, ? extends Object>) s -> s.length();
    Object o4 = (Serializable & Supplier<? extends String>) (() -> "");
  }

  // An explicitly typed lambda, whose parameter types determine the ground type arguments (JLS
  // 18.5.3).  The ground type of `Consumer<? super String>` is `Consumer<Object>`, not
  // `Consumer<String>`.  The ground type argument is the type of the lambda's parameter,
  // qualifiers included, so a lambda that returns its parameter, such as `(Object x) -> x` for
  // `UnaryOperator<? super String>`, type-checks.  `UnaryOperator` inherits its functional method
  // from `Function`.
  void explicitlyTypedLambdas() {
    Object o1 = (Serializable & Consumer<? super String>) (Object x) -> x.toString();
    Object o2 = (Serializable & Consumer<? super String>) (String x) -> x.length();
    Object o3 = (Serializable & UnaryOperator<? super String>) (Object x) -> x;
    Consumer<? super String> c1 = (Object x) -> x.toString();
    UnaryOperator<? super String> u1 = (Object x) -> x;
  }

  interface ListToObject<T> {
    Object apply(List<T> xs);
  }

  interface ListToString<T> {
    String apply(List<T> xs);
  }

  interface ListFunction<T> extends ListToObject<T>, ListToString<T> {}

  // `ListFunction` inherits two functional methods, neither of which overrides the other.  The
  // lambda is checked against both of them, and for each of them, the ground type argument is
  // determined by the lambda's parameter type, as for the functional method:
  // `ListFunction<Object>`.
  void explicitlyTypedLambdaInheritedMethods() {
    Object o1 = (Serializable & ListFunction<? super String>) (List<Object> xs) -> "";
  }

  // An unbounded wildcard, whose ground type argument is the bound of the type parameter.
  void unboundedWildcards() {
    Object o1 = (Serializable & Comparator<?>) (a, b) -> 0;
    Object o2 = (Serializable & NumberSupplier<?>) () -> 1;
    Object o3 = (Serializable & NumberSupplier<? extends Integer>) () -> 1;
  }

  // A raw functional interface, whose function type is erased (JLS 9.9).
  @SuppressWarnings("rawtypes")
  void rawTypes() {
    Object o1 = (Serializable & Supplier) IntersectionCastWildcard::m;
    Object o2 = (Serializable & Consumer) IntersectionCastWildcard::takeAny;
    Object o3 = (Serializable & Function) IntersectionCastWildcard::identity;
    Object o4 = (Serializable & Supplier) () -> "";
    Object o5 = (Serializable & Consumer) s -> {};
    Object o6 = (Serializable & Function) s -> s;
  }
}
