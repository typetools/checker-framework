// Test case for assigning a @MustCallAlias constructor parameter to an owning field of an object
// other than the one under construction.  With -ApermitInitializationLeak, the checker issues no
// error at the assignment to the field of the other object, which has the same class.  Closing the
// constructed object need not close the parameter, so the assignment does not satisfy the
// parameter's must-call-alias obligation.  An assignment through a cast of `this` does satisfy it.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

public class McaOtherReceiver implements Closeable {

  @Owning Closeable foo;

  // :: error: mustcallalias.out.of.scope
  public @MustCallAlias McaOtherReceiver(@MustCallAlias Closeable foo, McaOtherReceiver other) {
    other.foo = foo;
  }

  public @MustCallAlias McaOtherReceiver(@MustCallAlias Closeable foo) {
    this.foo = foo;
  }

  // A cast of `this` denotes the object under construction, as `this` does.
  public @MustCallAlias McaOtherReceiver(@MustCallAlias Closeable foo, int i) {
    ((McaOtherReceiver) this).foo = foo;
  }

  @Override
  @EnsuresCalledMethods(
      value = {"this.foo"},
      methods = {"close"})
  public void close() throws IOException {
    this.foo.close();
  }
}
