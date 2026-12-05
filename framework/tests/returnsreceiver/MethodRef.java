import org.checkerframework.common.returnsreceiver.qual.*;

public class MethodRef {

  @This MethodRef set(Object o) {
    return this;
  }

  interface Setter {
    @This Object consume(Object p);
  }

  // :: error: [methodref.receiver.bound]
  Setter co = this::set;

  void doNothing(@This MethodRef this) {}

  interface Fun {
    void run(@This Fun this);
  }

  Fun f = this::doNothing;
}
