# ScroogeCoin

For [Assignment 1](Assignment1.pdf) in Bitcoin and Cryptocurrency Technologies, I worked on validating transactions against a pool of unspent outputs. `TxHandler.java` checks and applies transactions. `MaxFeeTxHandler.java` explores how fees affect transaction selection.

## Run the local harness

With a JDK installed, run

```bash
git clone https://github.com/Yesy01/Scrooge-coin.git
cd Scrooge-coin
mkdir -p build
javac -d build *.java
java -cp build TestHarness
```

The harness prints the accepted transactions and the result of a fee-selection example.
