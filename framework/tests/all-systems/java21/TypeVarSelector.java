// A switch whose selector's type is a type variable bounded by a primitive wrapper, or by an
// intersection type that includes one.  A switch with no `case null` label unboxes such a selector.
// A constant case label is illegal for such a selector, so these switches use patterns and
// `default`.

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

@SuppressWarnings("all") // Just check for crashes.
public class TypeVarSelector {

  <T extends Integer> int pattern(T t) {
    return switch (t) {
      case Integer j -> j;
    };
  }

  <T extends Integer> int defaultOnly(T t) {
    switch (t) {
      default:
        return 1;
    }
  }

  <T extends Integer & Comparable<Integer>> int intersection(T t) {
    return switch (t) {
      case Integer j -> j;
    };
  }

  <T extends Integer & Comparable<Integer>> int intersectionCaseNull(T t) {
    return switch (t) {
      case null -> 0;
      case Integer j -> j;
    };
  }

  <T extends Integer & Comparable<Integer>> int intersectionDefaultOnly(T t) {
    switch (t) {
      default:
        return 1;
    }
  }
}
