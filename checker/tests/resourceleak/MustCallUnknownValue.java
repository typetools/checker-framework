// An owning value whose must-call type is @MustCallUnknown might be a resource.

import java.net.Socket;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class MustCallUnknownValue {

  // Returns a Socket, but the return type does not say so.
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

  // Returning the value passes it to the caller.
  @MustCallUnknown Object passToCaller() {
    return acquire();
  }
}
