// Test case for issue #8170:  a qualifier on a type argument of an enclosing type, as in
// `Gen<@Nullable String>.Inner`, is not dropped.
// https://github.com/typetools/checker-framework/issues/8170

import java.util.List;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;

public class Issue8170 {

  static class Gen<T extends @Nullable Object> {
    class Inner {
      void use(T arg) {}

      T get() {
        throw new AssertionError();
      }
    }

    class GenericInner<U extends @Nullable Object> {
      T get() {
        throw new AssertionError();
      }

      U getU() {
        throw new AssertionError();
      }
    }
  }

  Gen<@Nullable String>.Inner field;

  Issue8170(Gen<@Nullable String>.Inner field) {
    this.field = field;
  }

  void parameter(Gen<@Nullable String>.Inner i, @Nullable String nble) {
    i.use(nble);
    @Nullable String s = i.get();
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void nonNullTypeArgument(Gen<@NonNull String>.Inner i, @Nullable String nble) {
    // :: error: [argument]
    i.use(nble);
    @NonNull String t = i.get();
  }

  void field() {
    // :: error: [assignment]
    @NonNull String t = field.get();
  }

  void local(Gen<@Nullable String>.Inner i) {
    Gen<@Nullable String>.Inner local = i;
    // :: error: [assignment]
    @NonNull String t = local.get();
  }

  Gen<@Nullable String>.Inner returnType(Gen<@Nullable String>.Inner i) {
    return i;
  }

  void methodReturn(Gen<@Nullable String>.Inner i) {
    // :: error: [assignment]
    @NonNull String t = returnType(i).get();
  }

  void typeArgument(List<Gen<@Nullable String>.Inner> l) {
    // :: error: [assignment]
    @NonNull String t = l.get(0).get();
  }

  void array(Gen<@Nullable String>.Inner[] a) {
    // :: error: [assignment]
    @NonNull String t = a[0].get();
  }

  Gen<@Nullable String>.Inner[] arrayReturnType(Gen<@Nullable String>.Inner[] a) {
    return a;
  }

  void arrayMethodReturn(Gen<@Nullable String>.Inner[] a) {
    // :: error: [assignment]
    @NonNull String t = arrayReturnType(a)[0].get();
  }

  @SuppressWarnings("unchecked")
  void cast(Object o) {
    // :: error: [assignment]
    @NonNull String t = ((Gen<@Nullable String>.Inner) o).get();
  }

  void newInner() {
    Gen<@Nullable String>.Inner i = new Gen<@Nullable String>().new Inner();
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void genericInner(Gen<@Nullable String>.GenericInner<@NonNull String> g) {
    // :: error: [assignment]
    @NonNull String t = g.get();
    @NonNull String u = g.getU();
  }

  void annotatedInner(Gen<@Nullable String>.@NonNull Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void annotatedGenericInner(Gen<@Nullable String>.@NonNull GenericInner<@NonNull String> g) {
    // :: error: [assignment]
    @NonNull String t = g.get();
    @NonNull String u = g.getU();
  }

  static class A<X extends @Nullable Object> {
    class B<Y extends @Nullable Object> {
      class C {
        X getX() {
          throw new AssertionError();
        }

        Y getY() {
          throw new AssertionError();
        }
      }
    }
  }

  void twoLevels(A<@Nullable String>.B<@NonNull String>.C c) {
    // :: error: [assignment]
    @NonNull String x = c.getX();
    @NonNull String y = c.getY();
  }

  void twoLevelsReversed(A<@NonNull String>.B<@Nullable String>.C c) {
    @NonNull String x = c.getX();
    // :: error: [assignment]
    @NonNull String y = c.getY();
  }

  static class FieldOwner {
    class Inner {}

    Inner value = new Inner();
  }

  // The prefix of the member select `new FieldOwner().value` is a value, not a type.
  void fieldAccess() {
    Object x = new FieldOwner().value;
  }

  static class Super<T extends @Nullable Object> {
    class Inner {
      T get() {
        throw new AssertionError();
      }
    }
  }

  static class Sub<S extends @Nullable Object> extends Super<S> {}

  void inheritedInner(Sub<@Nullable String>.Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void inheritedInnerNonNull(Sub<@NonNull String>.Inner i) {
    @NonNull String t = i.get();
  }

  static class ListSub<S extends @Nullable Object> extends Super<List<S>> {}

  void rawInheritedInner(ListSub.Inner i) {}

  static class FieldOwnerSub extends FieldOwner {}

  // The prefix of the member select `new FieldOwnerSub().value` is a value, not a type.
  void fieldAccessThroughSubclass() {
    Object x = new FieldOwnerSub().value;
  }

  static class OuterOfSub<X extends @Nullable Object> {
    class SubOfSuper extends Super<X> {}
  }

  void inheritedInnerOuterTypeArgument(OuterOfSub<@Nullable String>.SubOfSuper.Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void inheritedInnerOuterTypeArgumentNonNull(OuterOfSub<@NonNull String>.SubOfSuper.Inner i) {
    @NonNull String t = i.get();
  }

  @DefaultQualifier(Nullable.class)
  void inheritedInnerDefaultQualifier(Sub<String>.@NonNull Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  // A default in the subclass does not override the type argument written in the prefix.
  @DefaultQualifier(value = NonNull.class, locations = TypeUseLocation.ALL)
  static class DefaultedSub<S extends @Nullable Object> extends Super<S> {}

  void inheritedInnerDefaultedSubclass(DefaultedSub<@Nullable String>.Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  // Computing the supertypes of ComparableSub requires the enclosing type of
  // `ComparableSub<S>.Inner`, which requires the supertypes of ComparableSub.
  static class ComparableSub<S extends @Nullable Object> extends Super<S>
      implements Comparable<ComparableSub<S>.Inner> {
    @Override
    public int compareTo(ComparableSub<S>.Inner o) {
      return 0;
    }
  }

  void inheritedInnerInImplementsClause(
      ComparableSub<@Nullable String> c, ComparableSub<@Nullable String>.Inner i) {
    c.compareTo(i);
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  // Computing the type of SelfBoundSub requires the enclosing type of `SelfBoundSub<S>.Inner`.
  static class SelfBoundSub<S extends SelfBoundSub<S>.Inner> extends Super<S> {}

  <S extends SelfBoundSub<S>.Inner> void inheritedInnerInTypeParameterBound(
      SelfBoundSub<S>.Inner i) {
    @NonNull Object t = i.get();
  }

  @DefaultQualifier(Nullable.class)
  void innerDefaultQualifier(Gen<String>.@NonNull Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  // The upper bound of T is @NonNull Object, because it is written explicitly.
  static class Strict<T extends Object> {
    class Inner {}

    class GenericInner<U extends @Nullable Object> {}

    class Middle {
      class Deeper {}
    }

    void newInner() {
      // :: error: [type.argument]
      Object i = new Strict<@Nullable String>.Inner();
      Object ok = new Strict<@NonNull String>.Inner();
      // :: error: [type.argument]
      Object anonymous = new Strict<@Nullable String>.Inner() {};
      Object okAnonymous = new Strict<@NonNull String>.Inner() {};
    }
  }

  static class StrictSub<S extends Object> extends Strict<S> {}

  // :: error: [type.argument]
  void strictInheritedInner(StrictSub<@Nullable String>.Inner i) {}

  void strictInheritedInnerNonNull(StrictSub<@NonNull String>.Inner i) {}

  // :: error: [type.argument]
  Strict<@Nullable String>.@Nullable Inner strictField;

  // :: error: [type.argument]
  void strictParameter(Strict<@Nullable String>.Inner i) {}

  // :: error: [type.argument]
  Strict<@Nullable String>.Inner strictReturn() {
    throw new AssertionError();
  }

  // :: error: [type.argument]
  void strictGenericInner(Strict<@Nullable String>.GenericInner<@Nullable String> g) {}

  // :: error: [type.argument]
  void strictAnnotatedInner(Strict<@Nullable String>.@NonNull Inner i) {}

  // :: error: [type.argument]
  void strictTypeArgument(List<Strict<@Nullable String>.Inner> l) {}

  // :: error: [type.argument]
  void strictExtendsWildcard(List<? extends Strict<@Nullable String>.Inner> l) {}

  // :: error: [type.argument]
  void strictSuperWildcard(List<? super Strict<@Nullable String>.Inner> l) {}

  // :: error: [type.argument]
  Strict<@Nullable String>.Inner @Nullable [] strictArrayField;

  // :: error: [type.argument]
  void strictArray(Strict<@Nullable String>.Inner[][] a) {}

  // :: error: [type.argument]
  void strictAnnotatedArray(Strict<@Nullable String>.Inner @NonNull [] a) {}

  // :: error: [type.argument]
  void strictArrayTypeArgument(List<Strict<@Nullable String>.Inner[]> l) {}

  void strictNonNullArray(Strict<@NonNull String>.Inner[] a) {}

  @SuppressWarnings("unchecked")
  void strictCast(Object o) {
    // :: error: [type.argument]
    Object i = (Strict<@Nullable String>.Inner) o;
  }

  @SuppressWarnings("unchecked")
  void strictNonNullCast(Object o) {
    Object i = (Strict<@NonNull String>.Inner) o;
  }

  @SuppressWarnings("unchecked")
  void strictIntersectionCast(Object o) {
    // :: error: [type.argument]
    Object i = (Strict<@Nullable String>.Inner & Runnable) o;
  }

  @SuppressWarnings("unchecked")
  void strictNonNullIntersectionCast(Object o) {
    Object i = (Strict<@NonNull String>.Inner & Runnable) o;
  }

  @SuppressWarnings("unchecked")
  void strictNestedCast(Object o) {
    Object i =
        (Strict<@NonNull String>.GenericInner<
                // :: error: [type.argument]
                Strict<@Nullable String>.Inner>)
            o;
  }

  @SuppressWarnings("unchecked")
  void strictExtendsWildcardCast(Object o) {
    // :: error: [type.argument]
    Object l = (List<? extends Strict<@Nullable String>.Inner>) o;
  }

  @SuppressWarnings("unchecked")
  void strictSuperWildcardCast(Object o) {
    // :: error: [type.argument]
    Object l = (List<? super Strict<@Nullable String>.Inner>) o;
  }

  @SuppressWarnings("unchecked")
  void strictNonNullWildcardCasts(Object o) {
    Object e = (List<? extends Strict<@NonNull String>.Inner>) o;
    Object s = (List<? super Strict<@NonNull String>.Inner>) o;
  }

  void strictNestedArray(
      Strict<@NonNull String>.GenericInner<
              // :: error: [type.argument]
              Strict<@Nullable String>.Inner>[]
          a) {}

  void strictUnboundedWildcard(List<?> l) {}

  void strictNonNullWildcards(
      List<? extends Strict<@NonNull String>.Inner> e,
      List<? super Strict<@NonNull String>.Inner> s) {}

  void strictNonNull(
      Strict<@NonNull String>.Inner i, Strict<@NonNull String>.GenericInner<@Nullable String> g) {}

  static class StrictOuter extends Strict<String> {
    static class StaticNested<T extends @Nullable Object> {}
  }

  // `StrictOuter.StaticNested` writes the component type of the array, not its type argument.
  // :: error: [type.argument]
  StrictOuter.StaticNested<Strict<@Nullable String>.Inner> @Nullable [] strictStaticNestedArray;

  void strictInstanceof(Strict<@NonNull String>.Inner i) {
    // :: error: [type.argument]
    if (i instanceof Strict<@Nullable String>.Inner) {}
    if (i instanceof Strict<@NonNull String>.Inner) {}
  }

  static class Lenient<T extends @Nullable Object> {
    class StrictInner<U extends Object> {}
  }

  // :: error: [type.argument]
  void strictInnerTypeArgument(Lenient<@Nullable String>.StrictInner<@Nullable String> s) {}

  // :: error: [type.argument]
  void strictInnerTypeArgumentArray(Lenient<@Nullable String>.StrictInner<@Nullable String>[] a) {}

  @SuppressWarnings("unchecked")
  void strictInnerTypeArgumentCast(Object o) {
    // :: error: [type.argument]
    Object s = (Lenient<@Nullable String>.StrictInner<@Nullable String>) o;
  }

  // :: error: [type.argument]
  void strictTypeArgumentArray(Strict<@Nullable String>[] a) {}

  @SuppressWarnings("unchecked")
  void strictTypeArgumentCast(Object o) {
    // :: error: [type.argument]
    Object s = (Strict<@Nullable String>) o;
  }

  // :: error: [type.argument]
  void strictTypeArgumentExtendsWildcard(List<? extends Strict<@Nullable String>> l) {}

  // :: error: [type.argument]
  void strictTypeArgumentSuperWildcard(List<? super Strict<@Nullable String>> l) {}

  @SuppressWarnings("unchecked")
  void strictGenericInnerCast(Object o) {
    // :: error: [type.argument]
    Object g = (Strict<@Nullable String>.GenericInner<String>) o;
    Object ok = (Strict<@NonNull String>.GenericInner<String>) o;
  }

  // The prefix `Strict<@Nullable String>.Middle` writes the enclosing type of `Deeper`, and the
  // prefix `Strict<@Nullable String>` writes the enclosing type of `Middle`.
  // :: error: [type.argument]
  Strict<@Nullable String>.Middle.@Nullable Deeper strictDeeperField;

  Strict<@NonNull String>.Middle.@Nullable Deeper okStrictDeeperField;

  @SuppressWarnings("unchecked")
  void strictDeeperCast(Object o) {
    // :: error: [type.argument]
    Object d = (Strict<@Nullable String>.Middle.Deeper) o;
    Object ok = (Strict<@NonNull String>.Middle.Deeper) o;
  }

  static class Parent<T extends @Nullable Object> {
    class Inner {}
  }

  static class Container {
    class Child<U extends @Nullable Object> extends Parent<U> {}
  }

  // `Inner` is a member of `Parent`, a superclass of `Child`.  The prefix
  // `Container.Child<@Nullable String>` is not the enclosing type of `Inner`, whose enclosing type
  // is `Parent<@Nullable String>`, and whose enclosing types do not include `Container`.
  Container.Child<@Nullable String>.@Nullable Inner inheritedInnerField;

  // The type path that javac records for `@Nullable` leads to the type argument of `Child` in the
  // type as written, `Container.Child<@Nullable String>.Inner`.  The Checker Framework applies the
  // path to the type of the parameter element, `Parent<String>.Inner`, in which the path leads
  // nowhere.
  // :: warning: [invalid.annotation.location.bytecode]
  void inheritedInner(Container.Child<@Nullable String>.Inner i) {
    Container.Child<@Nullable String>.Inner local = i;
  }

  // The enclosing type of `Container.Child<@Nullable String>.Inner` is the written prefix viewed as
  // an instance of `Parent`, namely `Parent<@Nullable String>`.
  void inheritedInnerEnclosingType(
      Parent<@Nullable String>.Inner nullableInner, Parent<@NonNull String>.Inner nonNullInner) {
    Container.Child<@Nullable String>.Inner ok = nullableInner;
    // The Checker Framework does not compare the type arguments of enclosing types, so it accepts
    // this assignment.
    Container.Child<@Nullable String>.Inner bad = nonNullInner;
    // The Checker Framework does not compare the type arguments of enclosing types, so it accepts
    // this assignment.
    Container.Child<@NonNull String>.Inner bad2 = nullableInner;
  }

  static class GenericParent<T extends @Nullable Object> {
    class GenericInner<V> {
      T get() {
        throw new AssertionError();
      }
    }
  }

  static class GenericChild<U extends @Nullable Object> extends GenericParent<U> {}

  // The enclosing type of `GenericChild<@Nullable String>.GenericInner<String>` is
  // `GenericParent<@Nullable String>`.
  void inheritedGenericInnerEnclosingType(
      GenericParent<@Nullable String>.GenericInner<String> nullableInner) {
    GenericChild<@Nullable String>.GenericInner<String> ok = nullableInner;
    // The Checker Framework does not compare the type arguments of enclosing types, so it accepts
    // this assignment.
    GenericChild<@NonNull String>.GenericInner<String> bad = nullableInner;
  }

  // The qualifier on the type argument of the prefix reaches the result of a method of the
  // inherited member type.
  void inheritedGenericInnerGetter(GenericChild<@Nullable String>.GenericInner<String> g) {
    // :: error: [assignment]
    @NonNull String t = g.get();
  }

  void inheritedGenericInnerGetterNonNull(GenericChild<@NonNull String>.GenericInner<String> g) {
    @NonNull String t = g.get();
  }

  static class GetterParent<T extends @Nullable Object> {
    class Inner {
      T get() {
        throw new AssertionError();
      }
    }
  }

  static class GetterChild<S extends @Nullable Object> extends GetterParent<S> {}

  // An unannotated type argument of the prefix receives the type-based default, as it does in the
  // direct form: `Void` is @Nullable.
  void voidInnerDirect(GetterParent<Void>.Inner i) {
    // :: error: [assignment]
    @NonNull Void v = i.get();
  }

  void voidInnerInherited(GetterChild<Void>.Inner i) {
    // :: error: [assignment]
    @NonNull Void v = i.get();
  }

  // An unannotated type argument of the prefix within a wildcard bound receives the bound's
  // defaults, as it does in the direct form.
  @DefaultQualifier(value = Nullable.class, locations = TypeUseLocation.UPPER_BOUND)
  void upperBoundInnerDirect(List<? extends GetterParent<String>.@NonNull Inner> l) {
    // :: error: [assignment]
    @NonNull String s = l.get(0).get();
  }

  @DefaultQualifier(value = Nullable.class, locations = TypeUseLocation.UPPER_BOUND)
  void upperBoundInnerInherited(List<? extends GetterChild<String>.@NonNull Inner> l) {
    // :: error: [assignment]
    @NonNull String s = l.get(0).get();
  }

  // An unannotated type argument of the prefix receives the defaults at the use site, as it does in
  // the direct form `GetterParent<String>.Inner` (see `innerDefaultQualifier`), not the defaults in
  // the scope of `GetterParent`.
  @DefaultQualifier(Nullable.class)
  void inheritedInnerDefaultQualifier(GetterChild<String>.@NonNull Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void inheritedInnerDefault(GetterChild<String>.Inner i) {
    @NonNull String t = i.get();
  }

  // A type in the initializer of a variable that has a @DefaultQualifier annotation receives the
  // defaults of the variable's scope.
  @SuppressWarnings("unchecked")
  void inheritedInnerDefaultQualifierOnVariable(Object o) {
    @DefaultQualifier(Nullable.class)
    // :: error: [dereference.of.nullable]
    int n = ((GetterChild<String>.@NonNull Inner) o).get().length();
  }

  static class StrictChild<B extends @NonNull Object> extends Parent<String> {}

  // The prefix `StrictChild<@Nullable String>` is not the enclosing type of `Inner`, but it is a
  // written type, so it is validated separately.
  // :: error: [type.argument]
  StrictChild<@Nullable String>.@Nullable Inner badStrictChildField;

  // :: error: [type.argument]
  StrictChild<@Nullable String>.@Nullable Inner @Nullable [] badStrictChildArrayField;

  StrictChild<@NonNull String>.@Nullable Inner @Nullable [] okStrictChildArrayField;

  @SuppressWarnings("unchecked")
  void strictChildCast(Object o) {
    // :: error: [type.argument]
    Object bad = (StrictChild<@Nullable String>.Inner[]) o;
    Object ok = (StrictChild<@NonNull String>.Inner[]) o;
  }

  // The unannotated type argument of the prefix receives the default of the method, so it is
  // @Nullable, which the bound of StrictChild forbids.
  @DefaultQualifier(Nullable.class)
  // :: error: [type.argument]
  void strictChildDefaultQualifier(StrictChild<String>.@NonNull Inner i) {}

  // The type of `SupplierSub<@Nullable String>.Inner` in the implements clause can be computed
  // while the supertypes of SupplierSub are being computed for another use of SupplierSub, such as
  // the parameter type of `supplierSubUse`.  `sub.get()` has the type argument of Supplier in that
  // implements clause, whose enclosing type is `Super<@Nullable String>`.
  void supplierSubUse(SupplierSub<String>.Inner i, SupplierSub<String> sub) {
    // :: error: [assignment]
    @NonNull String value = sub.get().get();
  }

  abstract static class SupplierSub<S extends @Nullable Object> extends Super<S>
      implements Supplier<SupplierSub<@Nullable String>.Inner> {}
}
