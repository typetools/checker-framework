// Tests a checker whose applier overrides shouldBeAnnotated so that a RETURN default applies only
// to a return type that is already annotated with @H2S1.
//
// The precedence list for method returnsBottom is
//     [ @H1S1 RETURN, @H2S1 OTHERWISE ]  ++  [ ..., @H1Bot RETURN, ... ]
// Under the standard applier the @H1Bot default is redundant, because the @H1S1 default fills the
// H1 hierarchy.  This applier does not apply the @H1S1 default, because the return type is not yet
// annotated with @H2S1.  Then the @H2S1 default applies, so the @H1Bot default applies too, and
// QualifierDefaults must not discard it.
//
// If it were discarded, the @H1Top OTHERWISE default would apply to the return type, and the
// assignment in useReturn would not type-check.

import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S1;

public class DependentShouldBeAnnotated {

  static @H1Bot @H2S1 Object bottomField;

  @DefaultQualifier(value = H1S1.class, locations = TypeUseLocation.RETURN)
  @DefaultQualifier(value = H2S1.class, locations = TypeUseLocation.OTHERWISE)
  static Object returnsBottom() {
    return bottomField;
  }

  static void useReturn() {
    @H1Bot @H2S1 Object ok = returnsBottom();
  }
}
