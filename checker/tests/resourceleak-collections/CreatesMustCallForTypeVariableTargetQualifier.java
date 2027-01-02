// An explicit `@MustCall` qualifier on a `@CreatesMustCallFor` target whose type is a type
// variable overrides the type variable's bound.

import java.net.Socket;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForTypeVariableTargetQualifier {

  @CreatesMustCallFor("#1")
  // :: error: creates.mustcall.for.invalid.target
  <T extends Socket> void resetEmpty(@MustCall({}) T target) {}

  @CreatesMustCallFor("#1")
  <T extends Socket> void resetUnqualified(T target) {}
}
