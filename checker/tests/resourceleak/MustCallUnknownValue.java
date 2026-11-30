// A value whose must-call type is @MustCallUnknown may be a resource, so dropping it is an error.

import java.net.Socket;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class MustCallUnknownValue {

  // The caller gets a Socket, but the return type does not say so.
  @MustCallUnknown Object acquire() {
    return new Socket();
  }

  void drop() {
    // :: error: required.method.not.known
    acquire();
  }

  void dropLocal() {
    // :: error: required.method.not.known
    @MustCallUnknown Object o = acquire();
  }
}
