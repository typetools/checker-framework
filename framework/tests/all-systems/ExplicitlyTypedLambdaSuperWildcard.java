// A lambda passed to a generic method whose parameter type is a functional interface with a
// `? super` wildcard type argument.  For an explicitly typed lambda, javac infers the ground type
// argument from the lambda's parameter types (JLS 18.5.3), so it can differ from the type argument
// that the Checker Framework infers for the method invocation.  For example, in
// `transform(nodes, (Object node) -> ...)` where `nodes` is an `Iterable<? extends CharSequence>`,
// the Checker Framework infers `F` as `CharSequence`, but the ground type of the lambda's target
// is `Function<Object, String>`.

import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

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

  // A parameter type that mentions the type variable without being the type variable, such as
  // `List<T>`, also determines the ground type argument:  it is `Object` for this lambda.

  interface ListConsumer<T> {
    void accept(List<T> list);
  }

  void listParameter() {
    ListConsumer<? super String> c = (List<Object> list) -> list.contains("");
  }

  // A lambda without parameters is explicitly typed, but its parameter types do not determine the
  // ground type argument, which is the lower bound.

  static void zeroParameters(Iterable<? extends CharSequence> nodes) {
    supply(nodes, () -> "");
  }

  // A raw type whose type parameter's bound is the raw type itself.  The Checker Framework
  // represents each type argument of a raw type as a wildcard whose extends bound is that bound, so
  // following the extends bounds of such type arguments never terminates.

  @SuppressWarnings("rawtypes")
  interface Recursive<E extends Recursive> {}

  interface RawFirst<T> {
    @SuppressWarnings("rawtypes")
    void take(Recursive a, T b);
  }

  interface Pair<T> {
    void accept(T a, T b);
  }

  @SuppressWarnings("rawtypes")
  void recursiveRawBound() {
    RawFirst<? super String> f = (Recursive a, String b) -> {};
    Pair<? super Recursive<?>> p = (Recursive<?> a, Recursive<?> b) -> {};
    // Two raw parts for `T`, whose greatest lower bound must not combine their type arguments.
    Pair<? super Recursive> raw = (Recursive a, Recursive b) -> {};
  }

  // A type that is not raw, whose type parameter's bound is that type itself.  The extends bound of
  // `?` in `SelfBounded<?>` is `SelfBounded<?>`, so following the extends bounds never terminates.

  interface SelfBounded<E extends SelfBounded<?>> {}

  interface SelfBoundedChild<E extends SelfBounded<?>> extends SelfBounded<E> {}

  interface ListSink<T> {
    void take(List<? super T> list);
  }

  void selfBoundedWildcard() {
    // The greatest lower bound of the two lambda parameter types.
    Pair<? super SelfBounded<?>> p = (SelfBounded<?> a, SelfBounded<?> b) -> {};
    // The lambda parameter constrains `T` at a contravariant position, where the ground type
    // argument is a least upper bound.  `ExplicitlyTypedLambdaSuperWildcardNullness.java` tests
    // operands neither of which is a subtype of the other.
    ListSink<? super SelfBoundedChild<?>> s = (List<? super SelfBounded<?>> list) -> {};
  }

  // Another type argument is `?` or `? extends X`, and its ground type argument is a type that is
  // written in the declared bound of the type parameter, such as `Collection<? extends Number>`.

  interface ToCollection<K, V extends Collection<? extends Number>> {
    V apply(K key);
  }

  void otherWildcardArgument(List<Integer> list) {
    ToCollection<? super String, ?> f1 = (Object key) -> list;
    ToCollection<? super String, ? extends List<? extends Number>> f2 = (Object key) -> list;
  }

  static <F> void supply(Iterable<? extends F> iterable, Supplier<? super F> supplier) {}

  static <F, T> Iterable<T> transform(
      Iterable<? extends F> iterable, Function<? super F, ? extends T> function) {
    throw new Error("implementation is irrelevant");
  }
}
