// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// javac checks a nested record pattern against the type of the record component in the Java type
// of the enclosing record pattern.  The inferred type of the enclosing record pattern can have a
// more specific component type, which no value of the nested record pattern's type can have.

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class ImpossibleNestedMatch {

  record Outer<T>(T value) implements Supplier<T> {
    public T get() {
      return value;
    }
  }

  record Inner<U>(U value) {}

  // No ArrayList is an Inner.
  void unrelatedClass(Supplier<ArrayList<String>> s) {
    if (s instanceof Outer<?>(Inner(var x))) {}
  }

  record NonGenericInner(String value) {
    public String value(@Untainted NonGenericInner this) {
      return value;
    }
  }

  // No ArrayList is a NonGenericInner, so its accessor is never invoked.
  void unrelatedNonGenericClass(Supplier<@Tainted ArrayList<String>> s) {
    if (s instanceof Outer<?>(NonGenericInner(var x))) {}
  }

  record GenericInner<U>(U value) {
    public U value(@Untainted GenericInner<U> this) {
      return value;
    }
  }

  // No String is a GenericInner, so its accessor is never invoked.
  void unrelatedNonParameterizedType(Supplier<@Tainted String> s) {
    if (s instanceof Outer<?>(GenericInner(var x))) {}
  }

  record IntegerSupplier<E>(E e) implements Supplier<Integer> {
    public Integer get() {
      throw new Error();
    }
  }

  // No Supplier<String> is a Supplier<Integer>.
  void conflictingTypeArgument(Supplier<Supplier<String>> s) {
    if (s instanceof Outer<?>(IntegerSupplier(var x))) {}
  }

  record IntegerSupplierUntaintedReceiver<E>(E e) implements Supplier<Integer> {
    public E e(@Untainted IntegerSupplierUntaintedReceiver<E> this) {
      return e;
    }

    public Integer get() {
      throw new Error();
    }
  }

  // No Supplier<String> is a Supplier<Integer>, so the accessor is never invoked.
  void conflictingProperTypeArgument(Supplier<@Tainted Supplier<String>> s) {
    if (s instanceof Outer<?>(IntegerSupplierUntaintedReceiver(var x))) {}
  }

  // A Supplier<V> can be a Supplier<Integer>, so the accessor might be invoked.
  <V> void typeVariableTypeArgument(Supplier<@Tainted Supplier<V>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(IntegerSupplierUntaintedReceiver(var x))) {}
  }

  interface HasT<T> {}

  record NumberHasT<U extends Number>(U u) implements HasT<U> {
    public U u(@Untainted NumberHasT<U> this) {
      return u;
    }
  }

  // No subtype of String is a subtype of Number.
  void conflictingWildcardBound(Supplier<@Tainted HasT<? extends String>> s) {
    if (s instanceof Outer<?>(NumberHasT(var x))) {}
  }

  // An Integer is a Number and a Comparable<Integer>.
  void compatibleWildcardBound(Supplier<@Tainted HasT<? extends Comparable<Integer>>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(NumberHasT(var x))) {}
  }

  // V can be instantiated by a subtype of Number, so the record pattern can match.  Inference
  // cannot relate V to the type parameter of NumberHasT.
  <V> void typeVariableConflictsWithBound(Supplier<@Tainted HasT<V>> s) {
    // :: error: [type.arguments.not.inferred]
    if (s instanceof Outer<?>(NumberHasT(var x))) {}
  }

  <V> void wildcardConflictsWithBound(Supplier<@Tainted HasT<? extends V>> s) {
    // :: error: [type.arguments.not.inferred]
    if (s instanceof Outer<?>(NumberHasT(var x))) {}
  }

  record SetHasT<U>(U u) implements HasT<Set<U>> {
    public U u(@Untainted SetHasT<U> this) {
      return u;
    }
  }

  // No HasT<List<String>> is a HasT<Set<U>>, for any U.
  void conflictingErasure(Supplier<@Tainted HasT<List<String>>> s) {
    if (s instanceof Outer<?>(SetHasT(var x))) {}
  }

  void sameErasure(Supplier<@Tainted HasT<Set<String>>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(SetHasT(var x))) {}
  }

  record SetArrayHasT<U>(U u) implements HasT<Set<U>[]> {
    public U u(@Untainted SetArrayHasT<U> this) {
      return u;
    }
  }

  // No HasT<List<String>[]> is a HasT<Set<U>[]>, for any U.
  void conflictingComponentErasure(Supplier<@Tainted HasT<List<String>[]>> s) {
    if (s instanceof Outer<?>(SetArrayHasT(var x))) {}
  }

  void sameComponentErasure(Supplier<@Tainted HasT<Set<String>[]>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(SetArrayHasT(var x))) {}
  }

  static class GenericOuter<A> {
    class InnerClass<B> {}
  }

  record InnerClassHasT<U>(U u) implements HasT<GenericOuter<Integer>.InnerClass<U>> {
    public U u(@Untainted InnerClassHasT<U> this) {
      return u;
    }
  }

  // No GenericOuter<String>.InnerClass<String> is a GenericOuter<Integer>.InnerClass<U>, for any U.
  void conflictingEnclosingType(
      Supplier<@Tainted HasT<GenericOuter<String>.InnerClass<String>>> s) {
    if (s instanceof Outer<?>(InnerClassHasT(var x))) {}
  }

  void sameEnclosingType(Supplier<@Tainted HasT<GenericOuter<Integer>.InnerClass<String>>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(InnerClassHasT(var x))) {}
  }

  interface HasTwo<A, B> {}

  record Same<U>(U u) implements HasTwo<U, U> {
    public U u(@Untainted Same<U> this) {
      return u;
    }
  }

  // No type is both String and Integer.
  void conflictingEqualBounds(Supplier<@Tainted HasTwo<String, Integer>> s) {
    if (s instanceof Outer<?>(Same(var x))) {}
  }

  void conflictingWildcards(Supplier<@Tainted HasTwo<? extends String, ? extends Integer>> s) {
    if (s instanceof Outer<?>(Same(var x))) {}
  }

  void compatibleEqualBounds(Supplier<@Tainted HasTwo<String, ? extends CharSequence>> s) {
    // :: error: [method.invocation]
    if (s instanceof Outer<?>(Same(var x))) {}
  }

  // V and W can be instantiated by the same type.
  <V, W> void differentTypeVariables(Supplier<@Tainted HasTwo<V, W>> s) {
    // :: error: [type.arguments.not.inferred]
    if (s instanceof Outer<?>(Same(var x))) {}
  }
}
