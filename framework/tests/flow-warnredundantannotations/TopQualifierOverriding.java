import org.checkerframework.common.subtyping.qual.Unqualified;
import org.checkerframework.framework.qual.ConditionalPostconditionAnnotation;
import org.checkerframework.framework.qual.PostconditionAnnotation;
import org.checkerframework.framework.qual.RequiresQualifier;
import org.checkerframework.framework.testchecker.util.Odd;

// Tests that override checking ignores a contract whose qualifier is the top qualifier.
// Therefore, a user can remove an annotation that is the subject of a "contracts.toptype" warning.
public class TopQualifierOverriding {

  // These postcondition annotations are not meta-annotated by `@InheritedAnnotation`, so an
  // overriding method does not inherit them.  By contrast, `@EnsuresQualifier` is inherited.

  @PostconditionAnnotation(qualifier = Unqualified.class)
  @interface EnsuresUnqualified {
    String[] value();
  }

  @ConditionalPostconditionAnnotation(qualifier = Unqualified.class)
  @interface EnsuresUnqualifiedIf {
    String[] expression();

    boolean result();
  }

  @PostconditionAnnotation(qualifier = Odd.class)
  @interface EnsuresOdd {
    String[] value();
  }

  abstract static class Super {
    String f;

    // :: warning: [contracts.toptype]
    @EnsuresUnqualified("f")
    abstract void ensuresTop();

    // :: warning: [contracts.toptype]
    @EnsuresUnqualifiedIf(expression = "f", result = true)
    abstract boolean ensuresTopIfTrue();

    // :: warning: [contracts.toptype]
    @EnsuresUnqualifiedIf(expression = "f", result = false)
    abstract boolean ensuresTopIfFalse();

    abstract void requiresNothing();

    @EnsuresOdd("f")
    abstract void ensuresOdd();
  }

  abstract static class Sub extends Super {
    @Override
    abstract void ensuresTop();

    @Override
    abstract boolean ensuresTopIfTrue();

    @Override
    abstract boolean ensuresTopIfFalse();

    @Override
    // :: warning: [contracts.toptype]
    @RequiresQualifier(expression = "f", qualifier = Unqualified.class)
    abstract void requiresNothing();

    // A contract whose qualifier is not the top qualifier is still checked.
    @Override
    // :: error: [contracts.postcondition.override]
    abstract void ensuresOdd();
  }
}
