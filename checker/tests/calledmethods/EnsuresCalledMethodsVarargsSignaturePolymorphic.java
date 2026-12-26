// File methodhandle.astub annotates `MethodHandle.invoke`, which is a signature polymorphic method,
// with `@EnsuresCalledMethodsVarargs("close")`.

import java.lang.invoke.MethodHandle;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.*;

class EnsuresCalledMethodsVarargsSignaturePolymorphic {

  void noArguments(MethodHandle h) throws Throwable {
    h.invoke();
  }

  void oneArgument(MethodHandle h, Socket s1, Socket s2) throws Throwable {
    h.invoke(s1);
    @CalledMethods("close") Socket s1_1 = s1;
    // :: error: [assignment]
    @CalledMethods("close") Socket s2_1 = s2;
  }

  void twoArguments(MethodHandle h, Socket s1, Socket s2) throws Throwable {
    h.invoke(s1, s2);
    @CalledMethods("close") Socket s1_1 = s1;
    @CalledMethods("close") Socket s2_1 = s2;
  }

  void primitiveArgument(MethodHandle h, Socket s1) throws Throwable {
    h.invoke(1, s1);
    @CalledMethods("close") Socket s1_1 = s1;
  }

  static class Holder {
    Socket sock;
  }

  void reassignedArgument(MethodHandle h, Holder s, Holder t) throws Throwable {
    // After the call, `s.sock` is `t.sock`, which was not passed to `invoke`.
    h.invoke(s.sock, s = t);
    // :: error: [assignment]
    @CalledMethods("close") Socket sock = s.sock;
  }
}
