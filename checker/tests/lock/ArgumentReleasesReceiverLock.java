// Test that a precondition on the receiver is checked after the arguments are evaluated, because
// evaluating an argument might release the receiver's lock.

import java.util.concurrent.locks.ReentrantLock;
import org.checkerframework.checker.lock.qual.Holding;
import org.checkerframework.checker.lock.qual.MayReleaseLocks;

public class ArgumentReleasesReceiverLock extends ReentrantLock {

  @Holding("this")
  void use(int i) {}

  @MayReleaseLocks
  static int release(ArgumentReleasesReceiverLock l) {
    l.unlock();
    return 0;
  }

  @MayReleaseLocks
  static void lockHeld(ArgumentReleasesReceiverLock l) {
    l.lock();
    l.use(0);
  }

  @MayReleaseLocks
  static void releasedByArgument(ArgumentReleasesReceiverLock l) {
    l.lock();
    // :: error: [contracts.precondition]
    l.use(release(l));
  }
}
