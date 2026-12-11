// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;

class WrapperThrows {
  @InheritableMustCall("close")
  static class UserStream extends InputStream {
    @Override
    public int read() {
      return -1;
    }
  }

  static void leakUserStreamIfWrapperThrows() throws IOException {
    UserStream u = new UserStream();
    // The wrapper is counted, because its class is in the JDK.  It is verified, because it is
    // closed.  If its constructor throws an exception, then no wrapper exists, and the leaked user
    // stream is not counted, because its class is not in the JDK.
    ObjectInputStream s = new ObjectInputStream(u);
    s.close();
  }
}
