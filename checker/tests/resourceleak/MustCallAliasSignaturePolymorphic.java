// File methodhandle.astub annotates the result and the parameter of `MethodHandle.invoke`, which is
// a signature polymorphic method, with @MustCallAlias.

import java.lang.invoke.MethodHandle;
import java.net.Socket;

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
}
