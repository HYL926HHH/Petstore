#!/bin/zsh
# Shared environment for this project's Maven and application launchers.
export JAVA_HOME="$HOME/Library/Java/JavaVirtualMachines/jdk-27.0.1.0.3.jdk/Contents/Home"
if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  print -u2 -- "JDK27 is missing at $JAVA_HOME. See the project README."
  return 1
fi
export PATH="$JAVA_HOME/bin:$PATH"
