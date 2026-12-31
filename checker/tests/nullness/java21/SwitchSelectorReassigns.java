import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A case label or a comparison does not refine an expression that names a variable that the
// selector
// expression or an operand of the comparison reassigns:  afterward, the expression denotes a
// different value than the one that was tested.
public class SwitchSelectorReassigns {

  static class Link {
    final @Nullable Link next;

    Link(@Nullable Link next) {
      this.next = next;
    }
  }

  static class SubLink extends Link {
    SubLink(@Nullable Link next) {
      super(next);
    }
  }

  enum Step {
    A,
    B;

    @Nullable Step next;
  }

  void typePattern(Link link) {
    @Nullable Link x = link;
    // :: error: [switching.nullable]
    switch (x = x.next) {
      case SubLink s -> {
        x.toString();
        // `x.next` is the field of the new value of `x`.
        // :: error: [dereference.of.nullable]
        x.next.toString();
      }
      default -> {}
    }
  }

  void enumConstant(Step step) {
    @Nullable Step x = step;
    // :: error: [switching.nullable]
    switch (x = x.next) {
      case A -> {
        x.toString();
        // :: error: [dereference.of.nullable]
        x.next.toString();
      }
      default -> {}
    }
  }

  void selectorDoesNotReassign(Link x) {
    @Nullable Link y;
    // :: error: [switching.nullable]
    switch (y = x.next) {
      case SubLink s -> {
        y.toString();
        x.next.toString();
      }
      default -> {}
    }
  }

  void comparison(Link link, Link other) {
    @Nullable Link x = link;
    if ((x = x.next) == other) {
      x.toString();
      // :: error: [dereference.of.nullable]
      x.next.toString();
    }
  }

  void comparisonDoesNotReassign(Link x, Link other) {
    @Nullable Link y;
    if ((y = x.next) == other) {
      y.toString();
      x.next.toString();
    }
  }

  void caseNull(Link link) {
    @Nullable Link x = link;
    switch (x = x.next) {
      case null -> {}
      default -> {
        x.toString();
        // :: error: [dereference.of.nullable]
        x.next.toString();
      }
    }
  }

  void caseNullDoesNotReassign(Link x) {
    @Nullable Link y;
    switch (y = x.next) {
      case null -> {}
      default -> {
        y.toString();
        x.next.toString();
      }
    }
  }

  void notEqualToNull(Link link) {
    @Nullable Link x = link;
    if ((x = x.next) != null) {
      x.toString();
      // :: error: [dereference.of.nullable]
      x.next.toString();
    }
  }

  void equalToNull(Link link) {
    @Nullable Link x = link;
    if (null == (x = x.next)) {
      return;
    }
    x.toString();
    // :: error: [dereference.of.nullable]
    x.next.toString();
  }

  void notEqualToNullDoesNotReassign(Link x) {
    @Nullable Link y;
    if ((y = x.next) != null) {
      y.toString();
      x.next.toString();
    }
  }
}
