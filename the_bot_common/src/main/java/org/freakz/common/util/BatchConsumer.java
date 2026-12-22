package org.freakz.common.util;

import java.io.IOException;
import java.util.List;

@FunctionalInterface
public interface BatchConsumer<T> {

  void accept(List<T> batch) throws IOException;
}
