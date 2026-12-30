import java.util.List;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S2;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Top;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2Top;

// With -AinvariantArrays, a subtype check of two arrays compares their component types for
// equality.  Each formal parameter of type Box gives the method's type variable an instantiation
// that ignores annotations, so each array type below is proper before inference compares it with
// another array type.  A component type such as `@H1Top B` has an explicit qualifier in the H1
// hierarchy only.  That qualifier is a bound on the other array's component type, even though the
// annotation of B in the H2 hierarchy is ignored.
public class IgnoredArrayComponentAnnotatedUse {
  static class Box<T extends @H1Top @H2Top Object> {}

  static <A extends @H1Top @H2Top Object> List<A[]> arrOf(Box<@H1Bot @H2Bot A> b, A other) {
    throw new RuntimeException();
  }

  static <B extends @H1Top @H2Top Object> List<@H1Top B[]> topArrOf(
      Box<@H1Bot @H2Bot B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @H1Top @H2Top Object> List<@H1S1 B[]> s1ArrOf(Box<@H1Bot @H2Bot B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @H1Top @H2Top Object> void between(List<? extends S> a, List<? super S> b) {}

  static <U extends @H1Top @H2Top Object> void explicitSupertype(
      Box<@H1Bot @H2Bot U> box, @H1S1 @H2S1 U s1, @H1S2 @H2S1 U s2) {
    // A = @H1Top U.
    between(arrOf(box, s1), topArrOf(box, s1));
    // A = @H1S1 U.
    between(arrOf(box, s1), s1ArrOf(box, s1));
    // No A is valid:  A is a supertype of @H1S2, so A is not @H1S1.
    // :: error: (argument)
    between(arrOf(box, s2), s1ArrOf(box, s2));
  }

  static <U extends @H1Top @H2Top Object> void explicitSubtype(
      Box<@H1Bot @H2Bot U> box, @H1S1 @H2S1 U s1, @H1S2 @H2S1 U s2) {
    // TODO: `between(topArrOf(box, s1), arrOf(box, s1))` should type-check, with A = @H1Top U.
    // The checker rejects it, because inference gives A no lower bound from `(@H1Top B)[] <: A[]`
    // when both array types are proper.  See
    // https://github.com/typetools/checker-framework/issues/8859 .

    // A = @H1S1 U.
    between(s1ArrOf(box, s1), arrOf(box, s1));
    // No A is valid:  A is a supertype of @H1S2, so A is not @H1S1.
    // :: error: (type.arguments.not.inferred)
    between(s1ArrOf(box, s2), arrOf(box, s2));
  }
}
