import java.util.List;
import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class Generics {

  static void listOfSettable(List<@SettableSeed Random> settables, List<Random> randoms) {
    settables.get(0).setSeed(1);
    // :: error: (method.invocation)
    randoms.get(0).setSeed(1);
    settables.add(new Random());
    // :: error: (argument)
    settables.add(randoms.get(0));
  }
}
