// File methodhandle.astub annotates the result and the parameter of `MethodHandle.invoke`, which is
// a signature polymorphic method, with @MustCallAlias.

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.net.Socket;
import org.checkerframework.checker.mustcall.qual.*;

class MustCallAliasSignaturePolymorphic {

  void noArguments(MethodHandle h) throws Throwable {
    Object o = h.invoke();
  }

  void twoArguments(MethodHandle h, Object a, Object b) throws Throwable {
    Object o = h.invoke(a, b);
  }

  void closeResult(MethodHandle h) throws Throwable {
    Socket s = new Socket("localhost", 5000);
    Object o = null;
    try {
      o = h.invoke(1, s);
    } finally {
      s.close();
    }
  }

  void neverClosed(MethodHandle h) throws Throwable {
    // :: error: [required.method.not.called]
    Socket s = new Socket("localhost", 5000);
    Object o = h.invoke(1, s);
  }

  @CreatesMustCallFor("#1")
  static void reset(Socket s) {}

  // The result is a resource alias in the Obligation of each of `a` and `b`.
  void resetResultOfTwoResources(MethodHandle h, @Owning Socket a, @Owning Socket b)
      throws Throwable {
    try {
      Socket r = (Socket) h.invoke(a, b);
      reset(r);
      r.close();
    } finally {
      try {
        a.close();
      } finally {
        b.close();
      }
    }
  }

  static void takeOwnership(@Owning Socket s) {
    try {
      s.close();
    } catch (IOException e) {
      // Nothing to do.
    }
  }

  // Passing the result to an @Owning parameter satisfies the Obligation of each of `a` and `b`.
  void transferResultOfTwoResources(MethodHandle h, @Owning Socket a, @Owning Socket b) {
    Socket r;
    try {
      r = (Socket) h.invoke(a, b);
    } catch (Throwable t) {
      takeOwnership(a);
      takeOwnership(b);
      return;
    }
    takeOwnership(r);
  }
}
