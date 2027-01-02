import org.checkerframework.common.subtyping.qual.Unqualified;
import org.checkerframework.framework.qual.ConditionalPostconditionAnnotation;
import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.qual.EnsuresQualifierIf;
import org.checkerframework.framework.qual.PostconditionAnnotation;
import org.checkerframework.framework.qual.RequiresQualifier;
import org.checkerframework.framework.testchecker.util.Odd;

public class ContractsOverridingSubtyping {
  static class Base {
    String f;
    @Odd String g;

    @RequiresQualifier(expression = "f", qualifier = Odd.class)
    void requiresOdd() {}

    @RequiresQualifier(expression = "f", qualifier = Unqualified.class)
    void requiresUnqual() {}

    @EnsuresQualifier(expression = "f", qualifier = Odd.class)
    void ensuresOdd() {
      f = g;
    }

    @EnsuresQualifier(expression = "f", qualifier = Unqualified.class)
    void ensuresUnqual() {}

    @EnsuresQualifierIf(expression = "f", result = true, qualifier = Odd.class)
    boolean ensuresIfOdd() {
      f = g;
      return true;
    }

    @EnsuresQualifierIf(expression = "f", result = true, qualifier = Unqualified.class)
    boolean ensuresIfUnqual() {
      return true;
    }
  }

  static class Derived extends Base {

    @Override
    @RequiresQualifier(expression = "f", qualifier = Unqualified.class)
    void requiresOdd() {}

    @Override
    @RequiresQualifier(expression = "f", qualifier = Odd.class)
    // :: error: [contracts.precondition.override]
    void requiresUnqual() {}

    @Override
    @EnsuresQualifier(expression = "f", qualifier = Unqualified.class)
    // :: error: [contracts.postcondition.override]
    void ensuresOdd() {
      f = g;
    }

    @Override
    @EnsuresQualifier(expression = "f", qualifier = Odd.class)
    void ensuresUnqual() {
      f = g;
    }

    @Override
    @EnsuresQualifierIf(expression = "f", result = true, qualifier = Unqualified.class)
    // :: error: [contracts.conditional.postcondition.true.override]
    boolean ensuresIfOdd() {
      f = g;
      return true;
    }

    @Override
    @EnsuresQualifierIf(expression = "f", result = true, qualifier = Odd.class)
    boolean ensuresIfUnqual() {
      f = g;
      return true;
    }
  }

  // Unlike @EnsuresQualifier, this annotation is not inherited by overriding methods.
  @PostconditionAnnotation(qualifier = Unqualified.class)
  @interface EnsuresUnqualified {
    String[] value();
  }

  // Unlike @EnsuresQualifierIf, this annotation is not inherited by overriding methods.
  @ConditionalPostconditionAnnotation(qualifier = Unqualified.class)
  @interface EnsuresUnqualifiedIf {
    String[] expression();

    boolean result();
  }

  // A contract whose qualifier is the top qualifier has no effect, so an override is legal even if
  // only one of the two methods has such a contract.
  abstract static class TopBase {
    String f;

    abstract void requiresNothing();

    @EnsuresUnqualified("f")
    abstract void ensuresUnqual();

    @EnsuresUnqualifiedIf(expression = "f", result = true)
    abstract boolean ensuresIfTrueUnqual();

    @EnsuresUnqualifiedIf(expression = "f", result = false)
    abstract boolean ensuresIfFalseUnqual();
  }

  abstract static class TopDerived extends TopBase {

    @Override
    @RequiresQualifier(expression = "f", qualifier = Unqualified.class)
    abstract void requiresNothing();

    @Override
    abstract void ensuresUnqual();

    @Override
    abstract boolean ensuresIfTrueUnqual();

    @Override
    abstract boolean ensuresIfFalseUnqual();
  }
}
