// An explicitly typed lambda whose target is a functional interface with a `? super` wildcard type
// argument, such as a lambda passed to a generic method.  javac infers the ground type argument
// from the lambda's parameter types (JLS 18.5.3), so it can differ from the lower bound of the
// wildcard, which for a method argument is the type argument that the Checker Framework infers for
// the method invocation.
//
// If the lambda's parameters accept every value that the target permits, that is, if the lower
// bound is a subtype of the corresponding part of the lambda's parameter types, then that part
// supplies the ground type argument, qualifiers included, restricted to the bound of the type
// parameter.  For example, for `Consumer<? super String> c = (@Nullable Object x) -> {}`, the
// ground type argument is `@Nullable Object`.
//
// The ground type argument falls back to the lower bound or to javac's type argument in two
// situations, with different consequences:
//  * The lambda's parameters do not accept every value that the target permits.  The ground type
//    argument has the qualifiers of the lower bound, so the lambda's parameter is incompatible with
//    the functional method's parameter (`lambda.param`, or `type.arguments.not.inferred` for a
//    method argument).
//  * The lambda's parameters accept every value that the target permits, but the corresponding
//    part of their types is not within the declared bound of the type parameter.  The ground type
//    argument is within that bound, and the lambda's parameter still accepts it, so there is no
//    `lambda.param` error.  The declared bound constrains the rest of the functional method, such
//    as the lambda's result (`return`).  See `javacWildcardArgument` and
//    `javacWildcardArgumentNullableResult`.

import java.io.Serializable;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

public class ExplicitlyTypedLambdaSuperWildcardNullness {

  static Iterable<String> nullableExplicitWider(Iterable<? extends @Nullable CharSequence> nodes) {
    return transform(nodes, (@Nullable Object node) -> String.valueOf(node));
  }

  static Iterable<String> nullableExplicitWiderNonNull(
      Iterable<? extends @Nullable CharSequence> nodes) {
    // :: error: [type.arguments.not.inferred]
    return transform(nodes, (Object node) -> node.toString());
  }

  static Iterable<String> nullableImplicit(Iterable<? extends @Nullable CharSequence> nodes) {
    return transform(nodes, node -> String.valueOf(node));
  }

  // The Checker Framework infers `F` as the type variable `E`.

  static <E extends @Nullable CharSequence> Iterable<String> typeVarExplicitWider(
      Iterable<E> nodes) {
    return transform(nodes, (@Nullable Object node) -> String.valueOf(node));
  }

  static <E extends @Nullable CharSequence> Iterable<String> typeVarExplicitWiderNonNull(
      Iterable<E> nodes) {
    // :: error: [type.arguments.not.inferred]
    return transform(nodes, (Object node) -> node.toString());
  }

  static <E extends @Nullable CharSequence> Iterable<String> typeVarExplicitBound(
      Iterable<? extends E> nodes) {
    return transform(nodes, (@Nullable CharSequence node) -> String.valueOf(node));
  }

  static <E extends @Nullable CharSequence> Iterable<String> typeVarImplicit(Iterable<E> nodes) {
    // :: error: [dereference.of.nullable]
    return transform(nodes, node -> node.toString());
  }

  // The ground type argument is the type of the lambda's parameter, but only if the lambda's
  // parameter accepts every value that the target permits.

  void nullableTarget() {
    Object o1 = (Serializable & Consumer<? super @Nullable String>) (@Nullable Object x) -> {};
    // :: error: [lambda.param]
    Object o2 = (Serializable & Consumer<? super @Nullable String>) (Object x) -> {};
    Consumer<? super @Nullable String> c1 = (@Nullable Object x) -> {};
    // :: error: [lambda.param]
    Consumer<? super @Nullable String> c2 = (Object x) -> {};
    UnaryOperator<? super @Nullable String> u1 = (@Nullable Object x) -> x;
    // :: error: [lambda.param]
    UnaryOperator<? super @Nullable String> u2 = (Object x) -> x;
    UnaryOperator<? super String> u3 = (@Nullable Object x) -> x;
  }

  // The lower bound is a type variable whose upper bound is nullable, so the target permits null.

  <E extends @Nullable CharSequence> void typeVarLowerBound() {
    Object o1 = (Serializable & Consumer<? super E>) (@Nullable Object x) -> {};
    // :: error: [lambda.param]
    Object o2 = (Serializable & Consumer<? super E>) (Object x) -> {};
    Consumer<? super E> c1 = (@Nullable Object x) -> {};
    // :: error: [lambda.param]
    Consumer<? super E> c2 = (Object x) -> x.toString();
  }

  // The type variable occurs inside the type of the functional method's parameter.  The ground type
  // argument is the corresponding part of the lambda parameter's type.

  interface ListConsumer<T> {
    void accept(List<T> list);
  }

  void listParameter() {
    ListConsumer<? super @Nullable String> c1 = (List<@Nullable Object> list) -> {};
    // :: error: [lambda.param]
    ListConsumer<? super @Nullable String> c2 = (List<Object> list) -> {};
  }

  // The lower bound has a nested qualifier, which the ground type argument keeps when javac's type
  // argument is a supertype of the lower bound.

  void nestedQualifier() {
    Consumer<? super ArrayList<@Nullable String>> c1 = (List<@Nullable String> xs) -> {};
    // :: error: [lambda.param]
    Consumer<? super ArrayList<@Nullable String>> c2 = (List<String> xs) -> xs.get(0).length();
  }

  // The type variable occurs in two parameter types.  The ground type argument is the greatest
  // lower bound of the lambda parameters' types, which both parameters accept.

  interface Pair<T> {
    void accept(T a, T b);
  }

  void twoParameters() {
    Pair<? super String> p1 = (@Nullable Object a, Object b) -> {};
    Pair<? super String> p2 = (Object a, @Nullable Object b) -> {};
    // :: error: [lambda.param]
    Pair<? super @Nullable String> p3 = (@Nullable Object a, Object b) -> {};
  }

  // The greatest lower bound of two uses of a type variable does not depend on their order.

  <E extends @Nullable Object> void twoTypeVariableParameters() {
    Pair<? super @NonNull E> p1 = (E a, @NonNull E b) -> {};
    Pair<? super @NonNull E> p2 = (@NonNull E a, E b) -> {};
  }

  // Arrays are covariant, so the greatest lower bound of two array types combines their component
  // types too, in either order.

  void twoArrayParameters() {
    Pair<? super String[]> p1 = (@Nullable Object[] a, Object[] b) -> {};
    Pair<? super String[]> p2 = (Object[] a, @Nullable Object[] b) -> {};
    Pair<? super String[][]> p3 = (@Nullable Object[][] a, Object[][] b) -> {};
    Pair<? super String[][]> p4 = (Object[][] a, @Nullable Object[][] b) -> {};
    // :: error: [lambda.param]
    Pair<? super @Nullable String[]> p5 = (@Nullable Object[] a, Object[] b) -> {};
  }

  // The ground type argument is within the bound of the type parameter, even if the lambda
  // parameter accepts more values.

  interface NonNullOp<T extends Object> {
    T apply(T value);
  }

  void boundedTypeParameter() {
    // :: error: [return]
    NonNullOp<? super String> o1 = (@Nullable Object value) -> null;
    NonNullOp<? super String> o2 = (@Nullable Object value) -> new Object();
  }

  // The lambda parameter's type is a type variable whose upper bound is nullable.  The ground type
  // argument is still within the non-null bound of the type parameter.

  <E extends @Nullable Object, F extends @NonNull E> NonNullOp<? super F> typeVarParameter(
      E result) {
    // :: error: [return]
    return (E value) -> result;
  }

  <E extends @Nullable Object, F extends @NonNull E> NonNullOp<? super F> typeVarParameterOk(
      @NonNull E result) {
    return (E value) -> result;
  }

  // The lambda parameter's type is a type variable whose upper bound is nullable, with an explicit
  // non-null qualifier.  The ground type argument keeps that qualifier.

  <E extends @Nullable Object> void nonNullTypeVarParameter() {
    Consumer<? super @NonNull E> c1 = (@NonNull E x) -> {};
    Consumer<? super @NonNull E> c2 = (@NonNull E x) -> x.toString();
  }

  // The Java types of the lambda parameter and of the lower bound are the same, but their
  // qualifiers differ.  The ground type argument is the lambda parameter's type argument.

  interface NullableListConsumer<T extends @Nullable Object> {
    void accept(List<T> list);
  }

  void sameJavaTypeDifferentQualifiers() {
    NullableListConsumer<? super String> c1 = (List<@Nullable String> list) -> {};
    NullableListConsumer<? super String> c2 = (List<String> list) -> {};
    // :: error: [lambda.param]
    NullableListConsumer<? super @Nullable String> c3 = (List<String> list) -> {};
    Consumer<? super String> c4 = (@Nullable String s) -> {};
  }

  // A nested qualifier of the lambda parameter's type violates the declared bound of the type
  // parameter.  The ground type argument is not the lambda parameter's type.

  interface NonNullListOp<T extends List<? extends @NonNull String>> {
    T apply(T xs);
  }

  void nestedQualifierViolatesBound() {
    NonNullListOp<? super ArrayList<String>> o1 =
        (List<? extends @Nullable String> xs) -> {
          List<@Nullable String> result = new ArrayList<>();
          result.add(null);
          // :: error: [return]
          return result;
        };
    NonNullListOp<? super ArrayList<String>> o2 = (List<? extends @NonNull String> xs) -> xs;
  }

  // The type variable occurs at an invariant position and at a contravariant position.  The ground
  // type argument is the part at the invariant position, which the other parameter also accepts.

  interface Both<T extends @Nullable Object> {
    void accept(List<T> values, List<? super T> sink);
  }

  void invariantAndContravariant() {
    Both<? super String> b = (List<@Nullable String> values, List<? super String> sink) -> {};
  }

  // The greatest lower bound of two lambda parameter types combines the bounds of their wildcard
  // type arguments, in either order.

  interface View<E extends @Nullable Object> {}

  void twoWildcardParameters() {
    Pair<? super View<String>> p1 =
        (View<? extends @Nullable String> a, View<? extends String> b) -> {};
    Pair<? super View<String>> p2 =
        (View<? extends String> a, View<? extends @Nullable String> b) -> {};
    Pair<? super View<? super @Nullable String>> p3 =
        (View<? super String> a, View<? super @Nullable String> b) -> {};
    Pair<? super View<? super @Nullable String>> p4 =
        (View<? super @Nullable String> a, View<? super String> b) -> {};
    // The greatest lower bound also combines the upper qualifiers of `super` wildcards.
    Pair<? super View<@NonNull ? super String>> p5 =
        (View<@Nullable ? super String> a, View<@NonNull ? super String> b) -> {};
    Pair<? super View<@NonNull ? super String>> p6 =
        (View<@NonNull ? super String> a, View<@Nullable ? super String> b) -> {};
  }

  // The least upper bound of two `super` bounds combines the `super` bounds of their own wildcard
  // type arguments with the greatest lower bound, array component types included, in either order.

  void nestedSuperWildcardParameters() {
    Pair<? super View<? super View<? super String[]>>> p1 =
        (View<? super View<? super String[]>> a,
            View<? super View<? super @Nullable String[]>> b) -> {};
    Pair<? super View<? super View<? super String[]>>> p2 =
        (View<? super View<? super @Nullable String[]>> a,
            View<? super View<? super String[]>> b) -> {};
    // The innermost `super` bounds differ only in their array component types, so this fails if
    // the least upper bound of array types does not combine their component types.
    Pair<? super View<? super View<? super String[]>[][]>> p3 =
        (View<? super View<? super String[]>[][]> a,
            View<? super View<? super @Nullable String[]>[][]> b) -> {};
    Pair<? super View<? super View<? super String[]>[][]>> p4 =
        (View<? super View<? super @Nullable String[]>[][]> a,
            View<? super View<? super String[]>[][]> b) -> {};
  }

  // The type variable occurs in the enclosing type of an inner type.

  static class Outer<U extends @Nullable Object> {
    class Inner {}
  }

  interface InnerOp<T extends @Nullable Object> {
    T apply(Outer<T>.Inner x);
  }

  void enclosingType() {
    // TODO: false positive.  The Checker Framework ignores the qualifiers of the type arguments of
    // an enclosing type, so it treats `Outer<@Nullable String>.Inner` as `Outer<String>.Inner`.
    // :: error: [return]
    InnerOp<? super String> op = (Outer<@Nullable String>.Inner x) -> null;
  }

  // `?` has the bound of the type parameter as its extends bound, so the greatest lower bound
  // combines it with the other wildcard's extends bound.

  void unboundedWildcardParameter() {
    Pair<? super View<String>> p1 = (View<?> a, View<? extends @NonNull Object> b) -> {};
    Pair<? super View<String>> p2 = (View<? extends @NonNull Object> a, View<?> b) -> {};
  }

  // A type argument that the type hierarchy treats as covariant is not at an invariant position,
  // and the greatest lower bound of two lambda parameter types combines such type arguments.

  @Covariant(0)
  interface CovView<E extends @Nullable Object> {}

  interface CovOp<T extends @Nullable Object> {
    void take(CovView<T> a, T b);
  }

  void covariantTypeArgument() {
    CovOp<? super String> o = (CovView<@Nullable String> a, String b) -> {};
    Pair<? super CovView<String>> p1 = (CovView<@Nullable String> a, CovView<String> b) -> {};
    Pair<? super CovView<String>> p2 = (CovView<String> a, CovView<@Nullable String> b) -> {};
  }

  // The lambda's result is compared to the greatest lower bound of the two lambda parameter types.
  // It keeps each nested `@Nullable` that both parameter types have, in either order, so it differs
  // from the lower bound.

  PairOp<? super Duo<String, String>> returnCovariantGlb1(Duo<@Nullable String, String> result) {
    return (Duo<@Nullable String, @Nullable String> a, Duo<@Nullable String, String> b) -> result;
  }

  PairOp<? super Duo<String, String>> returnCovariantGlb2(Duo<@Nullable String, String> result) {
    return (Duo<@Nullable String, String> a, Duo<@Nullable String, @Nullable String> b) -> result;
  }

  PairOp<? super Duo<String, String>> returnCovariantGlbNullable(
      Duo<@Nullable String, @Nullable String> result) {
    // :: error: [return]
    return (Duo<@Nullable String, @Nullable String> a, Duo<@Nullable String, String> b) -> result;
  }

  PairOp<? super Map<String, String>> returnWildcardGlb1(
      Map<? extends @Nullable String, ? extends String> result) {
    return (Map<? extends @Nullable String, ? extends @Nullable String> a,
        Map<? extends @Nullable String, ? extends String> b) -> result;
  }

  PairOp<? super Map<String, String>> returnWildcardGlb2(
      Map<? extends @Nullable String, ? extends String> result) {
    return (Map<? extends @Nullable String, ? extends String> a,
        Map<? extends @Nullable String, ? extends @Nullable String> b) -> result;
  }

  PairOp<? super String[][]> returnArrayGlb1(@Nullable String[][] result) {
    return (@Nullable String[] @Nullable [] a, @Nullable String[][] b) -> result;
  }

  PairOp<? super String[][]> returnArrayGlb2(@Nullable String[][] result) {
    return (@Nullable String[][] a, @Nullable String[] @Nullable [] b) -> result;
  }

  // Neither lambda parameter type is a subtype of the other, so their greatest lower bound differs
  // from both of them.

  @Covariant({0, 1, 2})
  interface Trio<
      A extends @Nullable Object, B extends @Nullable Object, C extends @Nullable Object> {}

  PairOp<? super Trio<String, String, String>> returnIncomparableGlb(
      Trio<@Nullable String, String, String> result) {
    return (Trio<@Nullable String, @Nullable String, String> a,
        Trio<@Nullable String, String, @Nullable String> b) -> result;
  }

  // A qualifier written on an occurrence of the type variable replaces that of the ground type
  // argument, so the corresponding part of the lambda parameter type does not constrain the primary
  // qualifiers of the ground type argument.

  interface AnnotatedOccurrence<T extends @Nullable Object> {
    void take(List<@Nullable T> xs, T y);
  }

  void annotatedOccurrence() {
    AnnotatedOccurrence<? super String> a = (List<@Nullable String> xs, String y) -> {};
  }

  // The type variable occurs only at contravariant positions.  The ground type argument is the
  // least upper bound of the corresponding parts and of the lower bound, because it must be a
  // supertype of each of them.

  @Covariant({0, 1})
  interface Duo<A extends @Nullable Object, B extends @Nullable Object> {}

  interface DuoSink<T extends @Nullable Object> {
    void take(List<? super T> xs);
  }

  void contravariantAndLowerBound() {
    DuoSink<? super Duo<@Nullable String, String>> s1 =
        (List<? super Duo<String, @Nullable String>> xs) -> {};
    DuoSink<? super Duo<@Nullable String, String>> s2 =
        (List<? super Duo<@Nullable String, @Nullable String>> xs) -> {};
    DuoSink<? super Duo<String, String>> s3 = (List<? super Duo<String, String>> xs) -> {};
  }

  // As above, but the lower bound is a subtype of the corresponding part, whose generic class
  // differs.  The least upper bound views the lower bound as its supertype `CovView<...>` before
  // combining the nested `super` bounds, so the array component of the result is non-null.

  interface CovChild<E extends @Nullable Object> extends CovView<E> {}

  void contravariantAndSubclassLowerBound() {
    DuoSink<? super CovChild<View<? super @Nullable String[]>>> s1 =
        (List<? super CovView<View<? super String[]>>> xs) -> {};
    // The same, with the direct superinterface as the lower bound.
    DuoSink<? super CovView<View<? super @Nullable String[]>>> s2 =
        (List<? super CovView<View<? super String[]>>> xs) -> {};
  }

  // The declared bound of the type parameter refers to another type parameter, or to the type
  // parameter itself.  The bound is checked with the ground type arguments substituted.

  interface SiblingOp<A extends @Nullable Object, B extends List<? extends @NonNull A>> {
    B apply(B x);
  }

  SiblingOp<String, ? super ArrayList<String>> siblingBound() {
    return (List<? extends @Nullable String> x) -> {
      List<@Nullable String> result = new ArrayList<>();
      result.add(null);
      // :: error: [return]
      return result;
    };
  }

  interface Contract<S extends @Nullable Object, E extends @Nullable Object> {
    E get();
  }

  @Covariant(0)
  interface Box<E extends @Nullable Object> extends Contract<Box<E>, E> {}

  interface ContractOp<T extends Contract<T, ? extends @NonNull String>> {
    T apply(T x);
  }

  ContractOp<? super Box<String>> selfReferentialBound(Box<@Nullable String> result) {
    // :: error: [return]
    return (Box<@Nullable String> x) -> result;
  }

  // The declared bound of the first type parameter refers to the second type parameter, whose
  // ground type argument is not known when the first one is grounded.  The bound is checked once
  // every ground type argument is known.

  interface DependentOp<
      A extends Contract<? super B, ? extends @NonNull String>, B extends @Nullable Object> {
    A apply(A x);
  }

  @Covariant(0)
  interface PlainBox<E extends @Nullable Object> extends Contract<Object, E> {}

  DependentOp<? super PlainBox<String>, ? super String> dependentBound(
      PlainBox<@Nullable String> result) {
    // :: error: [return]
    return (PlainBox<@Nullable String> x) -> result;
  }

  DependentOp<? super PlainBox<String>, ? super String> dependentBoundOk(PlainBox<String> result) {
    return (PlainBox<@Nullable String> x) -> result;
  }

  // Two ground type arguments come from the lambda's parameter types.  The second one, `List<?
  // extends @Nullable String>`, violates its own bound and falls back to javac's type argument.
  // The first one violates its bound only while the second one is unrepaired, so it is kept, and
  // the lambda may return null.  The result does not depend on the order of the type parameters.

  interface Holder<T extends @Nullable Object> {}

  interface OrderedFirst<A extends @Nullable Holder<? super B>, B extends List<? extends String>> {
    A apply(A a, B b);
  }

  interface OrderedSecond<B extends List<? extends String>, A extends @Nullable Holder<? super B>> {
    A apply(A a, B b);
  }

  OrderedFirst<? super Holder<? super List<? extends String>>, ? super ArrayList<String>>
      dependentBoundDeclaredFirst() {
    return (@Nullable Holder<? super List<? extends String>> a,
        List<? extends @Nullable String> b) -> null;
  }

  OrderedSecond<? super ArrayList<String>, ? super Holder<? super List<? extends String>>>
      dependentBoundDeclaredSecond() {
    return (@Nullable Holder<? super List<? extends String>> a,
        List<? extends @Nullable String> b) -> null;
  }

  // The ground type argument for `A` falls back to the lower bound, `List<String>`, which is within
  // its declared bound only if the ground type argument for `B` is `String`.  So `B` falls back to
  // its lower bound too, even though `@Nullable String` is within the declared bound of `B`, and
  // the lambda may not return null.  The result does not depend on the order of the type
  // parameters.

  interface FallbackBoundFirst<A extends List<? super B>, B extends @Nullable Object> {
    B apply(A a, B b);
  }

  interface FallbackBoundSecond<B extends @Nullable Object, A extends List<? super B>> {
    B apply(A a, B b);
  }

  void fallbackViolatesBound() {
    FallbackBoundFirst<? super List<String>, ? super String> f1 =
        // :: error: [return]
        (List<String> a, @Nullable String b) -> null;
    FallbackBoundSecond<? super String, ? super List<String>> f2 =
        // :: error: [return]
        (List<String> a, @Nullable String b) -> null;
    FallbackBoundFirst<? super List<String>, ? super String> f3 =
        (List<String> a, @Nullable String b) -> "";
    // `List<@Nullable String>` is within the declared bound of `A` when `B` is `@Nullable String`.
    FallbackBoundFirst<? super List<@Nullable String>, ? super String> f4 =
        (List<@Nullable String> a, @Nullable String b) -> null;
  }

  // The first lambda parameter does not accept null, which the target permits, so the ground type
  // argument for `A` falls back to javac's type argument, `View<? super String>`.  Its qualifiers
  // depend on the ground type argument for `B`:  to be within the declared bound, it must be
  // `@Nullable View<? super @Nullable String>`.  The result does not depend on the order of the
  // type parameters.

  interface FallbackFirst<A extends @Nullable View<? super B>, B extends @Nullable Object> {
    A apply(A a, B b);
  }

  interface FallbackSecond<B extends @Nullable Object, A extends @Nullable View<? super B>> {
    A apply(A a, B b);
  }

  FallbackFirst<? super @Nullable View<@Nullable Object>, ? super @Nullable String>
      dependentFallbackDeclaredFirst(View<? super String> result) {
    return (
        // :: error: [lambda.param]
        View<? super @Nullable String> a,
        @Nullable String b) ->
        // :: error: [return]
        result;
  }

  FallbackSecond<? super @Nullable String, ? super @Nullable View<@Nullable Object>>
      dependentFallbackDeclaredSecond(View<? super String> result) {
    return (
        // :: error: [lambda.param]
        View<? super @Nullable String> a,
        @Nullable String b) ->
        // :: error: [return]
        result;
  }

  // The lambda parameter's type violates the declared bound of the type parameter, so the ground
  // type argument is javac's type argument, `List<? extends String>`, rather than the lower bound,
  // `List<String>`.

  NonNullListOp<? super List<String>> javacWildcardArgument(
      List<? extends @NonNull String> result) {
    return (List<? extends @Nullable String> xs) -> result;
  }

  NonNullListOp<? super List<String>> javacWildcardArgumentNullableResult(
      List<? extends @Nullable String> result) {
    // :: error: [return]
    return (List<? extends @Nullable String> xs) -> result;
  }

  // Neither the lambda parameter's type nor javac's type argument with default qualifiers is a
  // valid ground type argument.  The ground type argument has the wildcards of javac's type
  // argument, `Map<? extends String, ? extends String>`, and the nested qualifiers of the lower
  // bound: `Map<? extends @Nullable String, ? extends @NonNull String>`.

  interface MapOp<T extends Map<? extends @Nullable String, ? extends @NonNull String>> {
    T apply(T x);
  }

  MapOp<? super Map<@Nullable String, String>> javacWildcardArgumentLowerBoundQualifiers(
      Map<? extends @Nullable String, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  MapOp<? super Map<@Nullable String, String>> javacWildcardArgumentLowerBoundQualifiersNullable(
      Map<? extends @Nullable String, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  // As above, but the type argument of the lower bound is itself a wildcard, `? extends @Nullable
  // String`, so the qualifiers of its extends bound are transferred to the extends bound of javac's
  // wildcard, `? extends CharSequence`.

  interface CharSequenceMapOp<
      T extends Map<? extends @Nullable CharSequence, ? extends @NonNull String>> {
    T apply(T x);
  }

  CharSequenceMapOp<? super Map<? extends @Nullable String, String>> lowerBoundWildcard(
      Map<? extends @Nullable CharSequence, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable CharSequence, ? extends @Nullable String> x) -> result;
  }

  CharSequenceMapOp<? super Map<? extends @Nullable String, String>> lowerBoundWildcardNullable(
      Map<? extends @Nullable CharSequence, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? extends @Nullable CharSequence, ? extends @Nullable String> x) -> result;
  }

  // As above, but the type argument of the lower bound is an array type, `String @Nullable []`,
  // so its qualifier is transferred to the extends bound of javac's wildcard, `? extends
  // Serializable`.

  interface SerializableMapOp<
      T extends Map<? extends @Nullable Serializable, ? extends @NonNull String>> {
    T apply(T x);
  }

  SerializableMapOp<? super Map<String @Nullable [], String>> lowerBoundArray(
      Map<? extends @Nullable Serializable, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable Serializable, ? extends @Nullable String> x) -> result;
  }

  SerializableMapOp<? super Map<String @Nullable [], String>> lowerBoundArrayNullable(
      Map<? extends @Nullable Serializable, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? extends @Nullable Serializable, ? extends @Nullable String> x) -> result;
  }

  // As above, but the type argument of the lower bound and of javac's type argument is a `super`
  // wildcard, `? super @Nullable String`, so its super bound is transferred to javac's wildcard,
  // `? super String`.

  interface SuperKeyMapOp<T extends Map<? super @Nullable String, ? extends @NonNull String>> {
    T apply(T x);
  }

  SuperKeyMapOp<? super Map<? super @Nullable String, String>> lowerBoundSuperWildcard(
      Map<? super @Nullable String, ? extends @NonNull String> result) {
    return (Map<? super @Nullable String, ? extends @Nullable String> x) -> result;
  }

  SuperKeyMapOp<? super Map<? super @Nullable String, String>> lowerBoundSuperWildcardNullable(
      Map<? super @Nullable String, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? super @Nullable String, ? extends @Nullable String> x) -> result;
  }

  // As above, but the key of the lower bound is `@Nullable Object` or `? super @Nullable Object`,
  // a supertype of the super bound of javac's wildcard, `? super String`, so its primary qualifier
  // is transferred to that super bound.

  SuperKeyMapOp<? super Map<@Nullable Object, String>> lowerBoundSupertypeKey(
      Map<? super @Nullable String, ? extends @NonNull String> result) {
    return (Map<? super @Nullable String, ? extends @Nullable String> x) -> result;
  }

  SuperKeyMapOp<? super Map<@Nullable Object, String>> lowerBoundSupertypeKeyNullable(
      Map<? super @Nullable String, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? super @Nullable String, ? extends @Nullable String> x) -> result;
  }

  SuperKeyMapOp<? super Map<? super @Nullable Object, String>> lowerBoundSuperSupertypeKey(
      Map<? super @Nullable String, ? extends @NonNull String> result) {
    return (Map<? super @Nullable String, ? extends @Nullable String> x) -> result;
  }

  // As `javacWildcardArgumentLowerBoundQualifiers`, but the lower bound is a type variable, whose
  // upper bound supplies the qualifiers.

  <E extends Map<@Nullable String, String>> MapOp<? super E> typeVarLowerBoundQualifiers(
      Map<? extends @Nullable String, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  <E extends Map<@Nullable String, String>> MapOp<? super E> typeVarLowerBoundQualifiersNullable(
      Map<? extends @Nullable String, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  // As above, but the lower bound is a non-null use of a type variable whose upper bound is
  // nullable.  The ground type argument is non-null, like the lower bound.

  <E extends @Nullable Map<@Nullable String, String>>
      MapOp<? super @NonNull E> nonNullTypeVarLowerBoundQualifiers(
          Map<? extends @Nullable String, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  <E extends @Nullable Map<@Nullable String, String>>
      MapOp<? super @NonNull E> nonNullTypeVarLowerBoundQualifiersNull() {
    // :: error: [return]
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> null;
  }

  // As above, but the upper bound of the type variable is itself a type variable.

  <D extends Map<@Nullable String, String>, E extends D>
      MapOp<? super E> typeVarBoundedByTypeVarLowerBoundQualifiers(
          Map<? extends @Nullable String, ? extends @NonNull String> result) {
    return (Map<? extends @Nullable String, ? extends @Nullable String> x) -> result;
  }

  // As `lowerBoundArray`, but the lower bound is a type variable whose upper bound is an
  // intersection type, one of whose bounds supplies the nested qualifiers.

  interface AbstractMapOp<
      T extends AbstractMap<? extends @Nullable Serializable, ? extends @NonNull String>> {
    T apply(T x);
  }

  <E extends HashMap<String @Nullable [], String> & Runnable>
      AbstractMapOp<? super E> intersectionLowerBoundQualifiers(
          AbstractMap<? extends @Nullable Serializable, ? extends @NonNull String> result) {
    return (AbstractMap<? extends @Nullable Serializable, ? extends @Nullable String> x) -> result;
  }

  <E extends HashMap<String @Nullable [], String> & Runnable>
      AbstractMapOp<? super E> intersectionLowerBoundQualifiersNullable(
          AbstractMap<? extends @Nullable Serializable, ? extends @Nullable String> result) {
    // :: error: [return]
    return (AbstractMap<? extends @Nullable Serializable, ? extends @Nullable String> x) -> result;
  }

  // As `lowerBoundSupertypeKey`, but the super bound of javac's wildcard is a type variable.

  interface NonNullMapValueOp<T extends Map<?, ? extends @NonNull String>> {
    T apply(T x);
  }

  <E extends @Nullable Object>
      NonNullMapValueOp<? super Map<@Nullable Object, String>> typeVarSuperBound(
          Map<? super @Nullable E, ? extends @NonNull String> result) {
    return (Map<? super @Nullable E, ? extends @Nullable String> x) -> result;
  }

  <E extends @Nullable Object>
      NonNullMapValueOp<? super Map<@Nullable Object, String>> typeVarSuperBoundNullable(
          Map<? super @Nullable E, ? extends @Nullable String> result) {
    // :: error: [return]
    return (Map<? super @Nullable E, ? extends @Nullable String> x) -> result;
  }

  <E extends @Nullable Object>
      NonNullMapValueOp<? super Map<@NonNull Object, String>> typeVarSuperBoundNonNull(
          Map<? super @NonNull E, ? extends @NonNull String> result) {
    return (Map<? super @NonNull E, ? extends @Nullable String> x) -> result;
  }

  <D extends @Nullable Object, E extends D>
      NonNullMapValueOp<? super Map<D, String>> typeVarSuperBoundTypeVarKey(
          Map<? super E, ? extends @NonNull String> result) {
    return (Map<? super E, ? extends @Nullable String> x) -> result;
  }

  // An occurrence of the type variable has a primary qualifier in the initialization hierarchy but
  // not in the nullness hierarchy, so it still constrains the nullness qualifier of the ground type
  // argument, which is `String`.

  interface InitializedOccurrence<T extends @Nullable Object> {
    void take(List<@Initialized T> xs, T y);
  }

  void initializedOccurrence() {
    InitializedOccurrence<? super String> a = (List<String> xs, @Nullable String y) -> {};
  }

  // The only occurrence of the type variable in the functional method's parameter types has a
  // primary qualifier, which substitution replaces.  The lambda parameter's type still determines
  // the nested qualifiers of the ground type argument, but not its primary qualifier.

  interface NullableParamOp<T extends @Nullable Object> {
    T apply(@Nullable T x);
  }

  NullableParamOp<? super CovView<String>> annotatedOccurrenceNested(
      CovView<@Nullable String> result) {
    return (@Nullable CovView<@Nullable String> x) -> result;
  }

  NullableParamOp<? super CovView<String>> annotatedOccurrenceNestedNullable(
      @Nullable CovView<@Nullable String> result) {
    // :: error: [return]
    return (@Nullable CovView<@Nullable String> x) -> result;
  }

  // The type variable occurs at an invariant position in the functional method's return type.  The
  // ground type argument is the lambda parameter's type, `@Nullable String`, even though the lower
  // bound, `String`, is also accepted by the lambda's parameter and would accept the lambda's
  // result.

  interface Factory<T extends @Nullable Object> {
    InvariantBox<T> make(T x);
  }

  interface InvariantBox<E extends @Nullable Object> {}

  Factory<? super String> invariantReturn(InvariantBox<String> result) {
    // TODO: false positive.  Grounding does not consider the lambda's result, so it cannot tell
    // that the lower bound would also be a valid ground type argument.  Preferring the lower bound
    // whenever the lambda's parameter accepts it would instead reject lambdas such as
    // `(@Nullable Object x) -> x` whose target is `UnaryOperator<? super String>`.  This matches
    // javac, which grounds the target from the lambda's parameter types alone (JLS 18.5.3):  javac
    // rejects `Factory<? super String> f = (CharSequence x) -> result`, because the ground type
    // argument is `CharSequence` and `InvariantBox<String>` is not an `InvariantBox<CharSequence>`.
    // :: error: [return]
    return (@Nullable String x) -> result;
  }

  Factory<? super String> invariantReturnNullable(InvariantBox<@Nullable String> result) {
    return (@Nullable String x) -> result;
  }

  // The type argument of the lower bound is a `super` wildcard with a qualifier on its upper bound,
  // which javac's wildcard, `? super String`, gets too.

  interface KeyedView<K extends @Nullable Object, E extends @Nullable Object> {}

  interface KeyedViewOp<T extends KeyedView<@NonNull ? super String, ? extends @NonNull String>> {
    T apply(T x);
  }

  KeyedViewOp<? super KeyedView<@NonNull ? super String, String>> superWildcardUpperBound(
      KeyedView<@NonNull ? super String, ? extends @NonNull String> result) {
    return (KeyedView<@Nullable ? super String, ? extends @Nullable String> x) -> result;
  }

  KeyedViewOp<? super KeyedView<@NonNull ? super String, String>> superWildcardUpperBoundNullable(
      KeyedView<@NonNull ? super String, ? extends @Nullable String> result) {
    // :: error: [return]
    return (KeyedView<@Nullable ? super String, ? extends @Nullable String> x) -> result;
  }

  // As `contravariantAndSubclassLowerBound`, but the subclass is not generic.

  interface CovViewChild extends CovView<View<? super @Nullable String[]>> {}

  void contravariantAndNonGenericSubclassLowerBound() {
    DuoSink<? super CovViewChild> s = (List<? super CovView<View<? super String[]>>> xs) -> {};
  }

  // The type variable occurs only at a contravariant position, and the lower bound is a subtype of
  // the corresponding part of the lambda parameter's type.  The ground type argument is that part.

  void contravariantAndSubtypeLowerBound() {
    // One type argument is `X`, and the other is `? super Y`.
    DuoSink<? super List<List<? super String[]>>> s1 =
        (List<? super List<? super List<String[]>>> xs) -> {};
    DuoSink<? super List<List<? super String>>> s2 =
        (List<? super List<? super List<String>>> xs) -> {};
    DuoSink<? super View<View<? super @Nullable String[]>>> s3 =
        (List<? super View<? extends View<? super String[]>>> xs) -> {};
    // `List<String[]>` is not a subtype of `List<? super @Nullable String[]>`.
    DuoSink<? super List<List<? super @Nullable String[]>>> s4 =
        // :: error: [lambda.param]
        (List<? super List<? super List<String[]>>> xs) -> {};
  }

  // Neither the lower bound nor the corresponding part is a subtype of the other.  The ground type
  // argument is their least upper bound, `Duo<View<? super String[]>, @Nullable String>`, whose
  // nested `super` bound is the greatest lower bound of the two `super` bounds.

  void contravariantAndIncomparableLowerBound() {
    DuoSink<? super Duo<View<? super @Nullable String[]>, @Nullable String>> s1 =
        (List<? super Duo<View<? super String[]>, String>> xs) -> {};
    DuoSink<? super CovChild<Duo<View<? super @Nullable String[]>, @Nullable String>>> s2 =
        (List<? super CovView<Duo<View<? super String[]>, String>>> xs) -> {};
  }

  // The extends bound of `?` in `SelfBounded<?>` is `SelfBounded<?>`, so following the extends
  // bounds of the operands of the least upper bound never terminates.

  interface SelfBounded<E extends SelfBounded<?>> {}

  void contravariantSelfBoundedWildcard() {
    DuoSink<? super Duo<@Nullable SelfBounded<?>, SelfBounded<?>>> s =
        (List<? super Duo<SelfBounded<?>, @Nullable SelfBounded<?>>> xs) -> {};
  }

  <E extends @Nullable Object> void contravariantTypeVariable() {
    DuoSink<? super @Nullable E> s1 = (List<? super E> xs) -> {};
    DuoSink<? super E> s2 = (List<? super @Nullable E> xs) -> {};
  }

  <E extends CovView<View<? super @Nullable String[]>>> void contravariantTypeVariableLowerBound() {
    DuoSink<? super E> s1 = (List<? super CovView<View<? super String[]>>> xs) -> {};
  }

  // Both lambda parameters accept the lower bound, but no `List<? super X>` is a subtype of both of
  // their types, because `List<String>` and `List<@Nullable String>` have no upper bound that is a
  // `List<String>` with some qualifiers.  The ground type argument is the lower bound.

  void inexpressibleGreatestLowerBound() {
    Pair<? super List<Object>> p1 =
        (List<? super List<String>> a, List<? super List<@Nullable String>> b) -> {};
    Pair<? super List<Object>> p2 =
        (List<? super List<@Nullable String>> a, List<? super List<String>> b) -> {};
  }

  // No type with the shape of javac's type argument, `Map<? extends Serializable, ...>`, is a
  // suitable ground type argument.  The ground type argument nevertheless has that shape rather
  // than that of the lower bound, `Map<String[], ...>`, because comparing the lambda's result to a
  // type whose type argument is an array type where javac's is a wildcard would crash.

  interface NonNullValueMapOp<
      T extends Map<? extends @NonNull Serializable, ? extends @NonNull String>> {
    T apply(T x);
  }

  NonNullValueMapOp<? super Map<String[], @Nullable String>> unsuitableShapeIncompatibleParameter(
      Map<? extends Serializable, ? extends String> result) {
    // :: error: [lambda.param]
    return (Map<? extends Serializable, ? extends String> x) -> result;
  }

  interface PairOp<T extends @Nullable Object> {
    T apply(T a, T b);
  }

  PairOp<? super Map<String[], Object>> unsuitableShapeInexpressibleGreatestLowerBound(
      Map<? extends Serializable, ? super List<String>> result) {
    // TODO: false positive.  Both parameters accept the lower bound, as in
    // `inexpressibleGreatestLowerBound`, but here the lambda's result is also compared to the
    // ground type argument.
    return (Map<? extends Serializable, ? super List<String>> a,
        // :: error: [lambda.param]
        Map<? extends Serializable, ? super List<@Nullable String>> b) -> result;
  }

  // The lambda parameter's type is a type variable, and the only occurrence of the functional
  // interface's type parameter has a primary qualifier.  The ground type argument is `E`.

  <E extends @Nullable Object, F extends E>
      NullableParamOp<? super F> annotatedOccurrenceTypeVariable(E result) {
    return (@Nullable E x) -> result;
  }

  // The lambda does not accept every value that the target permits.  There is an error only for the
  // incompatible parameter, not for the result or for the other parameter.

  <E extends @Nullable Object, F extends E> void incompatibleTypeVariableParameter() {
    // :: error: [lambda.param]
    UnaryOperator<? super @Nullable F> o = (E x) -> x;
    // :: error: [lambda.param]
    Pair<? super F> p = (E a, @NonNull E b) -> {};
  }

  // As above, but the first occurrence of the functional interface's type parameter has a primary
  // qualifier.  The ground type argument is `E`, whose upper bound is nullable, even though the
  // greatest lower bound of the lambda parameters' types is `@NonNull E`.

  interface NullableFirstPair<T extends @Nullable Object> {
    void accept(@Nullable T a, T b);
  }

  <E extends @Nullable Object, F extends @NonNull E>
      void incompatibleAnnotatedOccurrenceTypeVariable() {
    // :: error: [lambda.param]
    NullableFirstPair<? super F> p = (@NonNull E a, E b) -> {};
  }

  // Another type argument is `?`, whose ground type argument comes from the declared bound of its
  // type parameter or from the type of the other lambda parameter.

  interface OtherWildcardOp<T extends @Nullable Object, R extends List<? extends @NonNull Object>> {
    T apply(T t, R r);
  }

  void otherWildcard() {
    OtherWildcardOp<? super String, ?> o = (@Nullable Object x, List<String> r) -> x;
  }

  interface ToCollection<K, V extends Collection<? extends Number>> {
    V apply(K key);
  }

  void otherWildcardResult(List<Integer> list, @Nullable List<Integer> nullableList) {
    ToCollection<? super String, ?> f1 = (Object key) -> list;
    // :: error: [return]
    ToCollection<? super String, ?> f2 = (Object key) -> nullableList;
  }

  static <F, T> Iterable<T> transform(
      Iterable<? extends F> iterable, Function<? super F, ? extends T> function) {
    throw new Error("implementation is irrelevant");
  }
}
