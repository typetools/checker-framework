// A lambda passed to a generic method whose parameter type is a functional interface with a
// `? super` wildcard type argument.  For an explicitly typed lambda, javac infers the ground type
// argument from the lambda's parameter types (JLS 18.5.3), so it can differ from the type argument
// that the Checker Framework infers for the method invocation.  For example, in
// `transform(nodes, (Object node) -> ...)` where `nodes` is an `Iterable<? extends CharSequence>`,
// the Checker Framework infers `F` as `CharSequence`, but the ground type of the lambda's target
// is `Function<Object, String>`.

import java.util.function.Function;

public class ExplicitlyTypedLambdaSuperWildcard {

  static Iterable<String> explicitWider(Iterable<? extends CharSequence> nodes) {
    return transform(nodes, (Object node) -> node.toString());
  }

  static Iterable<String> explicitSame(Iterable<? extends CharSequence> nodes) {
    return transform(nodes, (CharSequence node) -> node.toString());
  }

  static Iterable<String> implicit(Iterable<? extends CharSequence> nodes) {
    return transform(nodes, node -> node.toString());
  }

  // The Checker Framework infers `F` as the type variable `E`.

  static <E extends CharSequence> Iterable<String> typeVarExplicitWider(Iterable<E> nodes) {
    return transform(nodes, (Object node) -> node.toString());
  }

  static <E extends CharSequence> Iterable<String> typeVarExplicitBound(
      Iterable<? extends E> nodes) {
    return transform(nodes, (CharSequence node) -> node.toString());
  }

  static <E extends CharSequence> Iterable<String> typeVarImplicit(Iterable<E> nodes) {
    return transform(nodes, node -> node.toString());
  }

  static <F, T> Iterable<T> transform(
      Iterable<? extends F> iterable, Function<? super F, ? extends T> function) {
    throw new Error("implementation is irrelevant");
  }
}
