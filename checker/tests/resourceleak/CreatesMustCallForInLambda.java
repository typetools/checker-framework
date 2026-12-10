// A @CreatesMustCallFor("this") method cannot call a @CreatesMustCallFor("this") method in a
// lambda, because the lambda can run after the method returns, and then nobody tracks the
// obligation that the call creates.

import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class CreatesMustCallForInLambda {
  @Owning InputStream is;

  Runnable resetter;

  @CreatesMustCallFor("this")
  void reset() {}

  @EnsuresCalledMethods(value = "this.is", methods = "close")
  public void close() throws IOException {
    is.close();
  }

  @CreatesMustCallFor("this")
  void resetDirectly() {
    this.reset();
  }

  @CreatesMustCallFor("this")
  void resetInLambda() {
    // :: error: [reset.not.owning]
    resetter = () -> this.reset();
  }

  @CreatesMustCallFor("this")
  void resetImplicitlyInLambda() {
    // :: error: [reset.not.owning]
    resetter = () -> reset();
  }
}
