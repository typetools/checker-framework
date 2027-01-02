import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

// Casts to a type whose type argument is a wildcard, where the expression type does not determine
// the primary qualifier of the type argument, and the upper bound of the type parameter is not a
// Java subtype of the upper bound of the wildcard.
public class UncheckedWildcardBound {
  interface Shared<T> {}

  // The annotation on T overwrites the qualifier of the type argument, so a Shared<@Tainted X> can
  // be a TaintedChild<@Untainted X>.
  interface TaintedChild<T> extends Shared<@Tainted T> {}

  interface TaintedNumberChild<T extends Number> extends Shared<@Tainted T> {}

  interface TaintedComparableChild<T extends Comparable<T>> extends Shared<@Tainted T> {}

  interface TaintedListChild<T extends List<? extends Number>> extends Shared<@Tainted T> {}

  interface UntaintedChild<T> extends Shared<@Untainted T> {}

  @Untainted static class Trusted {}

  void permitsEveryQualifier(Shared<@Tainted Integer> s) {
    TaintedChild<? extends @Tainted Integer> c = (TaintedChild<? extends @Tainted Integer>) s;
  }

  void primaryQualifier(Shared<@Tainted Integer> s) {
    TaintedChild<? extends @Untainted Integer> c =
        // :: warning: [cast.unsafe]
        (TaintedChild<? extends @Untainted Integer>) s;
  }

  void declaredBound(Shared<@Tainted Integer> s) {
    TaintedNumberChild<? extends @Tainted Integer> c =
        (TaintedNumberChild<? extends @Tainted Integer>) s;
  }

  void nestedWildcard(Shared<@Tainted List<?>> s) {
    TaintedChild<? extends @Tainted List<?>> c = (TaintedChild<? extends @Tainted List<?>>) s;
  }

  void nestedQualifier(Shared<@Tainted List<@Untainted String>> s) {
    TaintedChild<? extends @Tainted List<@Untainted String>> c =
        (TaintedChild<? extends @Tainted List<@Untainted String>>) s;
  }

  void nestedQualifierMismatch(Shared<@Tainted List<@Tainted String>> s) {
    TaintedChild<? extends @Tainted List<@Untainted String>> c =
        // :: warning: [cast.unsafe]
        (TaintedChild<? extends @Tainted List<@Untainted String>>) s;
  }

  void arrayComponent(Shared<@Untainted String @Tainted []> s) {
    TaintedChild<? extends @Untainted String @Tainted []> c =
        (TaintedChild<? extends @Untainted String @Tainted []>) s;
  }

  void arrayComponentMismatch(Shared<@Tainted String @Tainted []> s) {
    TaintedChild<? extends @Untainted String @Tainted []> c =
        // :: warning: [cast.unsafe]
        (TaintedChild<? extends @Untainted String @Tainted []>) s;
  }

  void genericDeclaredBound(Shared<@Tainted List<@Untainted Integer>> s) {
    TaintedListChild<? extends @Tainted List<@Untainted Integer>> c =
        (TaintedListChild<? extends @Tainted List<@Untainted Integer>>) s;
  }

  // Every Trusted is @Untainted, so the type argument cannot be @Tainted.
  void declarationBound(Shared<@Untainted Trusted> s) {
    UntaintedChild<? extends Trusted> c = (UntaintedChild<? extends Trusted>) s;
  }

  void noDeclarationBound(Shared<@Untainted String> s) {
    UntaintedChild<? extends @Untainted String> c =
        // :: warning: [cast.unsafe]
        (UntaintedChild<? extends @Untainted String>) s;
  }

  void lowerBound(Shared<@Tainted Integer> s) {
    TaintedChild<? super @Untainted Integer> c1 = (TaintedChild<? super @Untainted Integer>) s;
    TaintedChild<? super @Tainted Integer> c2 =
        // :: warning: [cast.unsafe]
        (TaintedChild<? super @Tainted Integer>) s;
  }

  void selfBounded(Shared<@Tainted Integer> s) {
    TaintedComparableChild<? extends @Tainted Integer> c =
        (TaintedComparableChild<? extends @Tainted Integer>) s;
  }

  void selfBoundedSameClass(Shared<@Tainted Integer> s) {
    TaintedComparableChild<? extends @Tainted Comparable<@Tainted Integer>> c =
        (TaintedComparableChild<? extends @Tainted Comparable<@Tainted Integer>>) s;
  }

  void unbounded(Shared<@Tainted Integer> s) {
    TaintedChild<?> c1 = (TaintedChild<?>) s;
    TaintedNumberChild<?> c2 = (TaintedNumberChild<?>) s;
    TaintedComparableChild<?> c3 = (TaintedComparableChild<?>) s;
  }

  // E can be instantiated by an @Untainted type.
  <E> void typeVariable(Shared<@Tainted E> s) {
    // :: warning: [cast.unsafe]
    TaintedChild<? extends E> c = (TaintedChild<? extends E>) s;
  }

  <E> void annotatedTypeVariable(Shared<@Tainted E> s) {
    TaintedChild<? extends @Tainted E> c = (TaintedChild<? extends @Tainted E>) s;
  }

  <E> void nestedTypeVariable(Shared<@Tainted List<? extends E>> s) {
    TaintedChild<? extends @Tainted List<? extends E>> c =
        (TaintedChild<? extends @Tainted List<? extends E>>) s;
  }
}
