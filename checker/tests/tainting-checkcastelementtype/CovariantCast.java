import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;
import org.checkerframework.framework.qual.HasQualifierParameter;

// Casts whose class has a type argument that is declared @Covariant.
public class CovariantCast {
  @Covariant(0)
  interface View<T> {}

  interface ViewB<T> extends View<T> {
    void set(T value);
  }

  // The type argument of View is covariant, so a lower bound does not constrain the type argument
  // of the value: a `ViewB<@Untainted String>` can be widened to `View<@Tainted String>` and then
  // to `View<? super @Tainted String>`.
  void wildcardLowerBound(View<? super @Tainted String> v) {
    // :: warning: [cast.unsafe]
    ViewB<? super @Tainted String> b = (ViewB<? super @Tainted String>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted String>`, which is not a `ViewB<? super @Tainted
  // String>`.
  void unsafeWildcardLowerBound(View<? super @Untainted String> v) {
    // :: warning: [cast.unsafe]
    ViewB<? super @Tainted String> b = (ViewB<? super @Tainted String>) v;
  }

  // The upper bound of the wildcard is the bottom qualifier, so the type argument cannot vary.
  void nestedBottomWildcard(View<@Untainted List<? extends @Untainted String>> v) {
    ViewB<@Untainted List<? extends @Untainted String>> b =
        (ViewB<@Untainted List<? extends @Untainted String>>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted List<? extends @Untainted String>>`.
  void unsafeNestedTopWildcard(View<@Untainted List<? extends @Tainted String>> v) {
    ViewB<@Untainted List<? extends @Tainted String>> b =
        // :: warning: [cast.unsafe]
        (ViewB<@Untainted List<? extends @Tainted String>>) v;
  }

  interface Exact<@Tainted T extends @Tainted Object> extends View<T> {
    void set(T value);
  }

  // The lower bound of the type parameter of Exact excludes @Untainted String, so every Exact that
  // is a View<@Tainted String> is an Exact<@Tainted String>.
  void castToLowerBoundedTypeParameter(View<@Tainted String> v) {
    Exact<@Tainted String> e = (Exact<@Tainted String>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted String>`.
  void unsafeCastToUnboundedTypeParameter(View<@Tainted String> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Tainted String> b = (ViewB<@Tainted String>) v;
  }

  @Covariant(0)
  interface View2<A, B> {}

  interface Both<T> extends View2<T, T> {
    void set(T value);
  }

  // The second, invariant, type argument of View2 determines T.  (If the type arguments of `v` were
  // wildcards, javac would issue an unchecked-cast warning, because their captures differ.)
  void determinedWildcardLowerBound(View2<@Tainted String, @Tainted String> v) {
    Both<? super @Tainted String> b = (Both<? super @Tainted String>) v;
  }

  // The second, invariant, type argument of View2 determines T.  The qualifiers of the type
  // arguments of Class never matter, so the wildcard within Class does not prevent that.
  void determinedClassWithWildcard(
      View2<@Tainted Class<? super @Tainted String>, @Tainted Class<? super @Tainted String>> v) {
    Both<@Tainted Class<? super @Tainted String>> b =
        (Both<@Tainted Class<? super @Tainted String>>) v;
  }

  // The qualifier of Class itself matters.
  void unsafeDeterminedClassWithWildcard(
      View2<@Tainted Class<? super @Tainted String>, @Tainted Class<? super @Tainted String>> v) {
    Both<@Untainted Class<? super @Tainted String>> b =
        // :: warning: [cast.unsafe]
        (Both<@Untainted Class<? super @Tainted String>>) v;
  }

  @Target(ElementType.TYPE_USE)
  @interface Marker {}

  interface BothMarked<T> extends View2<T, @Marker T> {
    void set(T value);
  }

  // @Marker is not a qualifier of the checker, so the second type argument still determines T.
  void foreignAnnotation(View2<@Tainted String, @Tainted String> v) {
    BothMarked<@Tainted String> b = (BothMarked<@Tainted String>) v;
  }

  @Covariant({0, 1})
  interface CovView2<A, B> {}

  interface WithClass<T> extends CovView2<T, Class<T>> {
    void set(T value);
  }

  // The subtype check ignores the type argument of Class, so Class<T> does not determine T.
  void classTypeArgument(CovView2<@Tainted String, Class<@Tainted String>> v) {
    // :: warning: [cast.unsafe]
    WithClass<@Tainted String> w = (WithClass<@Tainted String>) v;
  }

  interface WithInvariantClass<T> extends View2<T, Class<T>> {
    void set(T value);
  }

  // The second type argument of View2 is invariant, so the subtype check compares Class<T> by
  // structural equality, which compares the type argument of Class.  So Class<T> determines T.
  void invariantClassDetermines(View2<@Tainted String, Class<@Tainted String>> v) {
    WithInvariantClass<@Tainted String> w = (WithInvariantClass<@Tainted String>) v;
  }

  void unsafeInvariantClassMismatch(View2<@Tainted String, Class<@Untainted String>> v) {
    // :: warning: [cast.unsafe]
    WithInvariantClass<@Tainted String> w = (WithInvariantClass<@Tainted String>) v;
  }

  interface WithClassOfMap<T> extends View2<T, Class<Map<T, InvOuter<T>.Parent>>> {
    void set(T value);
  }

  // Structural equality compares the first type argument of Map, which determines T, even though
  // the cast check does not compare the type argument of InvOuter within a type argument of Class.
  void classWithEnclosingTypeDetermines(
      View2<@Tainted String, Class<Map<@Tainted String, InvOuter<@Tainted String>.Parent>>> v) {
    WithClassOfMap<@Tainted String> w = (WithClassOfMap<@Tainted String>) v;
  }

  void unsafeClassWithEnclosingTypeMismatch(
      View2<@Tainted String, Class<Map<@Untainted String, InvOuter<@Untainted String>.Parent>>> v) {
    // :: warning: [cast.unsafe]
    WithClassOfMap<@Tainted String> w = (WithClassOfMap<@Tainted String>) v;
  }

  interface WithClassOfEnclosing<T> extends View2<T, Class<InvOuter<T>.Parent>> {
    void set(T value);
  }

  // The only invariant occurrence of T is in an enclosing type within a type argument of Class,
  // which the cast check does not compare, so nothing determines T.
  void unsafeClassWithOnlyEnclosingType(
      View2<@Tainted String, Class<InvOuter<@Untainted String>.Parent>> v) {
    // :: warning: [cast.unsafe]
    WithClassOfEnclosing<@Tainted String> w = (WithClassOfEnclosing<@Tainted String>) v;
  }

  @Covariant(0)
  interface Box<E> {}

  // The wildcard has no proper subtype, so the covariant type argument of Box cannot vary.
  void covariantBoxOfWildcard(View<@Untainted Box<? extends @Untainted String>> v) {
    ViewB<@Untainted Box<? extends @Untainted String>> b =
        (ViewB<@Untainted Box<? extends @Untainted String>>) v;
  }

  @Covariant(0)
  interface TaintedBox<@Tainted E extends @Tainted Object> {}

  // The declared lower bound of the type parameter of TaintedBox excludes @Untainted String, so the
  // covariant type argument of TaintedBox cannot vary.
  void covariantBoxWithLowerBound(View<@Untainted TaintedBox<@Tainted String>> v) {
    ViewB<@Untainted TaintedBox<@Tainted String>> b =
        (ViewB<@Untainted TaintedBox<@Tainted String>>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted Box<@Untainted String>>`.
  void unsafeCovariantBox(View<@Untainted Box<@Tainted String>> v) {
    ViewB<@Untainted Box<@Tainted String>> b =
        // :: warning: [cast.unsafe]
        (ViewB<@Untainted Box<@Tainted String>>) v;
  }

  @SuppressWarnings("rawtypes")
  static class Node<T extends Node> {}

  // The type argument of a raw type is unknown.
  @SuppressWarnings("rawtypes")
  void recursiveRawType(View<@Untainted Node> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Untainted Node> b = (ViewB<@Untainted Node>) v;
  }

  // The upper bound of X forces its qualifier to be the bottom qualifier, and String has no type
  // arguments.
  <X extends @Untainted String> void bottomBoundedTypeVariable(View<X> v) {
    ViewB<X> b = (ViewB<X>) v;
  }

  // The upper bound of X forces its primary qualifier to be the bottom qualifier, but X can be
  // `@Untainted Box<@Tainted String>`, and the value of `v` can be a
  // `ViewB<@Untainted Box<@Untainted String>>`.
  <X extends @Untainted Object> void bottomBoundedTypeVariableWithTypeArguments(View<X> v) {
    // :: warning: [cast.unsafe]
    ViewB<X> b = (ViewB<X>) v;
  }

  // The second, invariant, type argument of View2 determines X.
  <X extends @Untainted Object> void determinedTypeVariable(View2<X, X> v) {
    Both<X> b = (Both<X>) v;
  }

  // The declared lower bound of the type parameter of Exact excludes @Untainted String.
  void castToLowerBoundedTypeParameterWildcard(View<? super @Tainted String> v) {
    Exact<? super @Tainted String> e = (Exact<? super @Tainted String>) v;
  }

  interface NestedSuper<T> extends View2<List<? super T>, T> {
    void set(T value);
  }

  // The second, invariant, type argument of View2 determines T, which the lower bound of the
  // wildcard mentions.
  void determinedNestedLowerBound(View2<List<? super @Tainted String>, @Tainted String> v) {
    NestedSuper<@Tainted String> n = (NestedSuper<@Tainted String>) v;
  }

  interface NestedSuperOnly<T> extends View<List<? super T>> {
    void set(T value);
  }

  // The type argument of List is invariant, so a NestedSuperOnly<T> that is a
  // View<List<? super @Tainted String>> has a T that is a supertype of @Tainted String.  @Tainted
  // String has no proper supertype, so T is @Tainted String.
  void lowerBoundDeterminedNestedLowerBound(View<List<? super @Tainted String>> v) {
    NestedSuperOnly<@Tainted String> n = (NestedSuperOnly<@Tainted String>) v;
  }

  // The value of `v` can be a `NestedSuperOnly<@Tainted String>`.
  void unsafeNestedLowerBoundWithProperSupertype(View<List<? super @Untainted String>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Untainted String> n = (NestedSuperOnly<@Untainted String>) v;
  }

  // The value of `v` is a `NestedSuperOnly<@Tainted String>`.
  void unsafeNestedLowerBoundDiffers(View<List<? super @Tainted String>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Untainted String> n = (NestedSuperOnly<@Untainted String>) v;
  }

  interface AnnotatedNestedSuperOnly<T> extends View<List<? super @Tainted T>> {
    void set(T value);
  }

  // The declaration fixes the lower bound to be @Tainted, whatever T is, so the value of `v` can
  // be an `AnnotatedNestedSuperOnly<@Untainted String>`.
  void annotatedNestedLowerBound(View<List<? super @Tainted String>> v) {
    // :: warning: [cast.unsafe]
    AnnotatedNestedSuperOnly<@Tainted String> n = (AnnotatedNestedSuperOnly<@Tainted String>) v;
  }

  @Covariant(0)
  interface CovList<E> {}

  interface CovNestedSuperOnly<T> extends View<CovList<? super T>> {
    void set(T value);
  }

  // The type argument of CovList is covariant, so the subtype check does not compare the lower
  // bound of the wildcard, and the value of `v` can be a `CovNestedSuperOnly<@Untainted String>`.
  void covariantNestedLowerBound(View<CovList<? super @Tainted String>> v) {
    // :: warning: [cast.unsafe]
    CovNestedSuperOnly<@Tainted String> n = (CovNestedSuperOnly<@Tainted String>) v;
  }

  interface UntaintedNestedSuperOnly<T extends @Untainted Object> extends View<List<? super T>> {
    void set(T value);
  }

  // As for lowerBoundDeterminedNestedLowerBound.  @Untainted String has a proper supertype, but not
  // within the declared upper bound of T, so T is @Untainted String.
  void upperBoundDeterminedNestedLowerBound(View<List<? super @Untainted String>> v) {
    UntaintedNestedSuperOnly<@Untainted String> n = (UntaintedNestedSuperOnly<@Untainted String>) v;
  }

  // As for lowerBoundDeterminedNestedLowerBound.  String is final and has no type arguments, so
  // @Tainted S has no proper supertype, so T is @Tainted S.
  <S extends String> void typeVariableDeterminedNestedLowerBound(View<List<? super @Tainted S>> v) {
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  // S can be `Box<@Untainted String>`, and the value of `v` can be a
  // `NestedSuperOnly<@Tainted Box<@Tainted String>>`.
  <S> void unsafeTypeVariableWithTypeArguments(View<List<? super @Tainted S>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  // The value of `v` can be a `NestedSuperOnly<@Tainted S>`.
  <S> void unsafeTypeVariableNestedLowerBoundWithProperSupertype(
      View<List<? super @Untainted S>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Untainted S> n = (NestedSuperOnly<@Untainted S>) v;
  }

  // The invariant type argument of the expression bound ViewB<@Tainted String> determines T.
  <X extends ViewB<@Tainted String> & View<@Tainted String>> void sameClassExpressionBound(X x) {
    ViewB<@Tainted String> b = (ViewB<@Tainted String>) x;
  }

  // The expression bound ViewB<@Tainted String> is not a ViewB<@Untainted String>.
  <X extends ViewB<@Tainted String> & View<@Tainted String>> void unsafeSameClassExpressionBound(
      X x) {
    // :: warning: [cast.unsafe]
    ViewB<@Untainted String> b = (ViewB<@Untainted String>) x;
  }

  // The upper bound of Y permits a narrower qualifier.
  <Y extends @Tainted Object> void topBoundedTypeVariable(View<Y> v) {
    // :: warning: [cast.unsafe]
    ViewB<Y> b = (ViewB<Y>) v;
  }

  interface ClassOnly<T> extends View<Class<T>> {
    void set(T value);
  }

  // T appears only within the type argument of Class, which the subtype check ignores, so the
  // value of `v` can be a `ClassOnly<@Untainted String>`.
  void classTypeArgumentOnly(View<Class<@Tainted String>> v) {
    // :: warning: [cast.unsafe]
    ClassOnly<@Tainted String> c = (ClassOnly<@Tainted String>) v;
  }

  interface ClassBounded<T extends Number> extends View<Class<T>> {}

  // The wildcard permits every qualifier that the type argument can have.
  void classTypeArgumentWildcard(View<Class<@Tainted Integer>> v) {
    ClassBounded<? extends @Tainted Integer> c = (ClassBounded<? extends @Tainted Integer>) v;
  }

  // The value of `v` can be a `ClassOnly<@Tainted List<@Tainted String>>`.
  void classTypeArgumentNestedWildcard(View<Class<@Tainted List<@Untainted String>>> v) {
    ClassOnly<? extends @Tainted List<@Untainted String>> c =
        // :: warning: [cast.unsafe]
        (ClassOnly<? extends @Tainted List<@Untainted String>>) v;
  }

  static final class Cell<T> {}

  // Cell is final and its type argument is invariant, so X is exactly
  // `@Untainted Cell<@Tainted String>`.
  <X extends @Untainted Cell<@Tainted String>> void finalInvariantBoundedTypeVariable(View<X> v) {
    ViewB<X> b = (ViewB<X>) v;
  }

  // X can be `@Untainted Cell<@Untainted String>`.
  <X extends @Untainted Cell<? extends @Tainted String>> void finalWildcardBoundedTypeVariable(
      View<X> v) {
    // :: warning: [cast.unsafe]
    ViewB<X> b = (ViewB<X>) v;
  }

  @Covariant(0)
  static final class CovCell<T> {}

  // X can be `@Untainted CovCell<@Untainted String>`.
  <X extends @Untainted CovCell<@Tainted String>> void finalCovariantBoundedTypeVariable(
      View<X> v) {
    // :: warning: [cast.unsafe]
    ViewB<X> b = (ViewB<X>) v;
  }

  interface Shared<T> {}

  @Covariant(0)
  interface CovariantShared<T> extends Shared<T> {}

  interface SharedB<T> extends Shared<T> {
    void set(T value);
  }

  // Shared is invariant, but CovariantShared is covariant, so the value of `c` can be a
  // `CovariantShared<@Untainted String>` and a `SharedB<@Untainted String>`.
  void sidecastFromCovariantThroughInvariant(CovariantShared<@Tainted String> c) {
    // :: warning: [cast.unsafe]
    SharedB<@Tainted String> b = (SharedB<@Tainted String>) c;
  }

  interface BoxSuperA<T> extends View<Box<? super T>> {}

  interface BoxSuperB<T> extends View<Box<? super T>> {
    void set(T value);
  }

  // Box is covariant, so `Box<? super @Untainted String>` and `Box<? super @Tainted String>` are
  // subtypes of each other, but they are not the same type:  the value of `a` can be a
  // `BoxSuperB<@Untainted String>`.
  void sidecastWithDifferentWildcardLowerBounds(BoxSuperA<@Untainted String> a) {
    // :: warning: [cast.unsafe]
    BoxSuperB<@Tainted String> b = (BoxSuperB<@Tainted String>) a;
  }

  // The subtype check ignores the type arguments of Class, so the type argument of View does not
  // vary.
  void classOfWildcard(View<@Untainted Class<? extends @Tainted String>> v) {
    ViewB<@Untainted Class<? extends @Tainted String>> b =
        (ViewB<@Untainted Class<? extends @Tainted String>>) v;
  }

  // The subtype check ignores the type arguments of Class, so a difference in the lower bound of a
  // wildcard within them does not make the type arguments of View differ.
  void classOfLowerBoundedWildcard(View<@Untainted Class<? super @Untainted String>> v) {
    ViewB<@Untainted Class<? super @Tainted String>> b =
        (ViewB<@Untainted Class<? super @Tainted String>>) v;
  }

  @Covariant(0)
  static class CovOuter<T> {
    class Parent {}

    class Child extends Parent {}
  }

  // The type argument of the enclosing type is covariant, so a `CovOuter<@Untainted String>.Child`
  // is also a `CovOuter<@Tainted String>.Child`.
  void covariantEnclosingType(CovOuter<@Untainted String>.Parent p) {
    CovOuter<@Tainted String>.Child c = (CovOuter<@Tainted String>.Child) p;
  }

  void unsafeCovariantEnclosingType(CovOuter<@Tainted String>.Parent p) {
    // :: warning: [cast.unsafe]
    CovOuter<@Untainted String>.Child c = (CovOuter<@Untainted String>.Child) p;
  }

  static class InvOuter<T> {
    class Parent {}

    class Child extends Parent {}
  }

  // The type argument of the enclosing type is invariant.
  void invariantEnclosingType(InvOuter<@Untainted String>.Parent p) {
    // :: warning: [cast.unsafe]
    InvOuter<@Tainted String>.Child c = (InvOuter<@Tainted String>.Child) p;
  }

  // S can be `CovCell<@Untainted String>`, and the value of `v` can be a
  // `NestedSuperOnly<@Tainted CovCell<@Tainted String>>`.
  <S extends CovCell<@Untainted String>> void unsafeTypeVariableWithWiderTypeArgument(
      View<List<? super @Tainted S>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  // Cell is final and its type argument is invariant, so @Tainted S has no proper supertype.
  <S extends Cell<@Untainted String>> void typeVariableWithInvariantTypeArgument(
      View<List<? super @Tainted S>> v) {
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  @Covariant({0, 1})
  static final class Pair<A, B> {}

  // Each type variable is exactly its bound, so the cast is safe.  The bound of each type variable
  // mentions the previous type variable twice.  The Checker Framework represents the bound of X6
  // as a tree that contains 2^6 copies of X0, so a much longer chain of type variables makes the
  // Checker Framework run out of memory, even without -AcheckCastElementType.
  <
          X0 extends @Untainted String,
          X1 extends @Untainted Pair<X0, X0>,
          X2 extends @Untainted Pair<X1, X1>,
          X3 extends @Untainted Pair<X2, X2>,
          X4 extends @Untainted Pair<X3, X3>,
          X5 extends @Untainted Pair<X4, X4>,
          X6 extends @Untainted Pair<X5, X5>>
      void repeatedFinalBounds(View<X6> v) {
    ViewB<X6> b = (ViewB<X6>) v;
  }

  @Covariant(0)
  static final class UntaintedCovCell<E extends @Untainted Object> {}

  // The declared upper bound of the type parameter of UntaintedCovCell excludes @Tainted String, so
  // the type argument of UntaintedCovCell cannot be widened.  Therefore, @Tainted S has no proper
  // supertype.
  <S extends UntaintedCovCell<@Untainted String>> void typeVariableWithUpperBoundedTypeArgument(
      View<List<? super @Tainted S>> v) {
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  // As for typeVariableWithUpperBoundedTypeArgument, but without a type variable.
  void upperBoundedTypeArgument(
      View<List<? super @Tainted UntaintedCovCell<@Untainted String>>> v) {
    NestedSuperOnly<@Tainted UntaintedCovCell<@Untainted String>> n =
        (NestedSuperOnly<@Tainted UntaintedCovCell<@Untainted String>>) v;
  }

  // The declared upper bound of the type parameter of UntaintedCovCell does not constrain the type
  // argument of CovCell, so the value of `v` can be a
  // `NestedSuperOnly<@Tainted UntaintedCovCell<@Untainted CovCell<@Tainted String>>>`.
  <S extends UntaintedCovCell<@Untainted CovCell<@Untainted String>>>
      void unsafeTypeVariableWithNestedWiderTypeArgument(View<List<? super @Tainted S>> v) {
    // :: warning: [cast.unsafe]
    NestedSuperOnly<@Tainted S> n = (NestedSuperOnly<@Tainted S>) v;
  }

  @Covariant(1)
  static final class DependentBound<A, B extends A> {}

  // The type argument for A is invariant, so it is @Untainted String.  It is the upper bound of B,
  // so the type argument for B cannot be widened.
  void dependentUpperBoundedTypeArgument(
      View<List<? super @Tainted DependentBound<@Untainted String, @Untainted String>>> v) {
    NestedSuperOnly<@Tainted DependentBound<@Untainted String, @Untainted String>> n =
        (NestedSuperOnly<@Tainted DependentBound<@Untainted String, @Untainted String>>) v;
  }

  // The type argument for A permits the type argument for B to be widened, so the value of `v` can
  // be a `NestedSuperOnly<@Tainted DependentBound<@Tainted String, @Tainted String>>`.
  void unsafeDependentUpperBoundedTypeArgument(
      View<List<? super @Tainted DependentBound<@Tainted String, @Untainted String>>> v) {
    NestedSuperOnly<@Tainted DependentBound<@Tainted String, @Untainted String>> n =
        // :: warning: [cast.unsafe]
        (NestedSuperOnly<@Tainted DependentBound<@Tainted String, @Untainted String>>) v;
  }

  @Covariant({0, 1})
  static final class CovDependentBound<A, B extends A> {}

  // Both type arguments can be widened together, so the value of `v` can be a
  // `NestedSuperOnly<@Tainted CovDependentBound<@Tainted String, @Tainted String>>`.
  void unsafeCovariantDependentUpperBoundedTypeArgument(
      View<List<? super @Tainted CovDependentBound<@Untainted String, @Untainted String>>> v) {
    NestedSuperOnly<@Tainted CovDependentBound<@Untainted String, @Untainted String>> n =
        // :: warning: [cast.unsafe]
        (NestedSuperOnly<@Tainted CovDependentBound<@Untainted String, @Untainted String>>) v;
  }

  @Covariant({0, 1})
  static final class UntaintedPair<A extends @Untainted Object, B extends @Untainted Object> {}

  // Each type variable has no proper supertype within the declared upper bounds, so the cast is
  // safe.  As in repeatedFinalBounds, each bound mentions the previous type variable twice.
  <
          X0 extends @Untainted String,
          X1 extends @Untainted UntaintedPair<@Untainted X0, @Untainted X0>,
          X2 extends @Untainted UntaintedPair<@Untainted X1, @Untainted X1>,
          X3 extends @Untainted UntaintedPair<@Untainted X2, @Untainted X2>>
      void repeatedUpperBoundedTypeArguments(View<List<? super @Untainted X3>> v) {
    UntaintedNestedSuperOnly<@Untainted X3> n = (UntaintedNestedSuperOnly<@Untainted X3>) v;
  }

  // The subtype check compares the invariant type argument of the expression bound
  // ViewB<List<? super @Untainted String>> by structural equality, which does not compare the
  // lower bound of the wildcard, so that bound does not determine T.  The value of `x` can be a
  // `ViewB<List<? super @Untainted String>>`.
  <X extends ViewB<List<? super @Untainted String>> & View<List<? super @Untainted String>>>
      void unsafeSameClassNestedLowerBound(X x) {
    // :: warning: [cast.unsafe]
    ViewB<List<? super @Tainted String>> b = (ViewB<List<? super @Tainted String>>) x;
  }

  interface Wrap<E> {}

  interface WrapNested<E> extends View2<E, Wrap<List<? super E>>> {
    void set(E value);
  }

  // The subtype check compares the invariant type argument Wrap<...> by structural equality, which
  // does not compare the lower bound of the wildcard, so the value of `v` can be a
  // `WrapNested<@Untainted String>`.
  void unsafeLowerBoundWithinInvariantTypeArgument(
      View2<@Tainted String, Wrap<List<? super @Tainted String>>> v) {
    // :: warning: [cast.unsafe]
    WrapNested<@Tainted String> w = (WrapNested<@Tainted String>) v;
  }

  interface CovWrapNested<E> extends CovView2<E, Wrap<List<? super E>>> {
    void set(E value);
  }

  // The type argument of Wrap is invariant, so the subtype check compares it by structural
  // equality, and the value of `v` can be a `CovWrapNested<@Untainted String>`.
  void unsafeLowerBoundWithinCovariantTypeArgument(
      CovView2<@Tainted String, Wrap<List<? super @Tainted String>>> v) {
    // :: warning: [cast.unsafe]
    CovWrapNested<@Tainted String> w = (CovWrapNested<@Tainted String>) v;
  }

  @Covariant(0)
  interface ReadOnly<T> extends View<CovList<? super T>> {}

  // Whatever the type argument of a ReadOnly is, it is a subtype of @Tainted String, and ReadOnly
  // is covariant, so every ReadOnly is a `ReadOnly<@Tainted String>`.
  void covariantTargetNestedLowerBound(View<CovList<? super @Tainted String>> v) {
    ReadOnly<@Tainted String> r = (ReadOnly<@Tainted String>) v;
  }

  // As for covariantTargetNestedLowerBound.
  <S extends String> void covariantTargetTypeVariable(View<CovList<? super @Tainted S>> v) {
    ReadOnly<@Tainted S> r = (ReadOnly<@Tainted S>) v;
  }

  @Covariant(0)
  static class ReadOnlyOuter<X> {
    class Child implements View<CovList<? super X>> {}
  }

  // As for covariantTargetNestedLowerBound, but the covariant type parameter is that of an
  // enclosing class.
  void covariantEnclosingTargetNestedLowerBound(View<CovList<? super @Tainted String>> v) {
    Object c = (ReadOnlyOuter<@Tainted String>.Child) v;
  }

  // The value of `v` can be a `ReadOnlyOuter<@Tainted String>.Child`.
  void unsafeCovariantEnclosingTargetNestedLowerBound(View<CovList<? super @Tainted String>> v) {
    // :: warning: [cast.unsafe]
    Object c = (ReadOnlyOuter<@Untainted String>.Child) v;
  }

  // S can be `Box<@Untainted String>`, and the value of `v` can be a
  // `ReadOnly<@Tainted Box<@Tainted String>>`.
  <S> void unsafeCovariantTargetTypeVariable(View<CovList<? super @Tainted S>> v) {
    // :: warning: [cast.unsafe]
    ReadOnly<@Tainted S> r = (ReadOnly<@Tainted S>) v;
  }

  // The value of `v` can be a `ReadOnly<@Tainted String>`.
  void unsafeCovariantTargetNestedLowerBound(View<CovList<? super @Tainted String>> v) {
    // :: warning: [cast.unsafe]
    ReadOnly<@Untainted String> r = (ReadOnly<@Untainted String>) v;
  }

  interface ClassChild<T> extends Shared<Class<T>> {
    void set(T value);
  }

  // The subtype check compares the invariant type argument of Shared by structural equality, which
  // compares the type argument of Class, so it determines T.
  void invariantClassTypeArgument(Shared<Class<@Untainted String>> s) {
    ClassChild<@Untainted String> c = (ClassChild<@Untainted String>) s;
  }

  interface ClassLowerBoundChild<T> extends Shared<List<? super Class<T>>> {
    void set(T value);
  }

  // Structural equality does not compare the lower bound of a wildcard, so the value of `s` can be
  // a `ClassLowerBoundChild<@Untainted String>`.
  void unsafeClassInWildcardLowerBound(Shared<List<? super Class<@Tainted String>>> s) {
    // :: warning: [cast.unsafe]
    ClassLowerBoundChild<@Tainted String> c = (ClassLowerBoundChild<@Tainted String>) s;
  }

  interface ArrayChild<E> extends View<E[]> {
    void set(E value);
  }

  // Array components are covariant, so the value of `v` can be an `ArrayChild<@Untainted String>`.
  // With -AinvariantArrays, the cast is safe; see InvariantArrayCast.java.
  void unsafeArrayComponent(View<@Tainted String[]> v) {
    // :: warning: [cast.unsafe]
    ArrayChild<@Tainted String> c = (ArrayChild<@Tainted String>) v;
  }

  @HasQualifierParameter(Tainted.class)
  static class Buffer {}

  @Covariant(0)
  interface BufferView<E extends Buffer> {}

  interface BufferChild<E extends Buffer> extends BufferView<E> {}

  // Buffer has a qualifier parameter, so @Untainted Buffer is not a subtype of @Tainted Buffer, and
  // the type argument of the value cannot vary.
  void qualifierParameter(BufferView<@Tainted Buffer> v) {
    Object c = (BufferChild<@Tainted Buffer>) v;
  }

  // As for qualifierParameter, the type argument of the value is @Tainted Buffer, which the
  // wildcard
  // contains.
  void qualifierParameterWildcard(BufferView<@Tainted Buffer> v) {
    Object c = (BufferChild<? super @Tainted Buffer>) v;
  }

  // Object has no qualifier parameter, so the value of `v` can be a `ViewB<@Untainted Object>`,
  // which is not a `ViewB<? super @Tainted Buffer>`.
  void unsafeQualifierParameterWildcardSupertype(View<@Tainted Object> v) {
    // :: warning: [cast.unsafe]
    Object c = (ViewB<? super @Tainted Buffer>) v;
  }

  static class PlainBuffer {}

  @Covariant(0)
  interface PlainBufferView<E extends PlainBuffer> {}

  interface PlainBufferChild<E extends PlainBuffer> extends PlainBufferView<E> {}

  // PlainBuffer has no qualifier parameter, so the value of `v` can be a
  // `PlainBufferChild<@Untainted PlainBuffer>`.
  void unsafeNoQualifierParameter(PlainBufferView<@Tainted PlainBuffer> v) {
    // :: warning: [cast.unsafe]
    Object c = (PlainBufferChild<@Tainted PlainBuffer>) v;
  }

  // As for unsafeNoQualifierParameter.
  void unsafeNoQualifierParameterWildcard(PlainBufferView<@Tainted PlainBuffer> v) {
    // :: warning: [cast.unsafe]
    Object c = (PlainBufferChild<? super @Tainted PlainBuffer>) v;
  }

  interface ListChild<T> extends View<List<T>> {
    void set(T value);
  }

  // The upper bound of X is not captured, so the type argument of View is a wildcard.  The
  // invariant type argument of List determines T.
  <X extends View<? extends List<@Untainted String>>> void wildcardInTypeVariableBound(X x) {
    ListChild<@Untainted String> c = (ListChild<@Untainted String>) x;
  }

  // The value of `x` is a `ListChild<@Untainted String>`.
  <X extends View<? extends List<@Untainted String>>> void unsafeWildcardInTypeVariableBound(X x) {
    // :: warning: [cast.unsafe]
    ListChild<@Tainted String> c = (ListChild<@Tainted String>) x;
  }
}
