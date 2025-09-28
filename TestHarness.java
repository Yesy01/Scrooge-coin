import java.security.*;
import java.util.ArrayList;

/**
 * Simple test harness for TxHandler and MaxFeeTxHandler.
 *
 * Instructions:
 * - Put this file in the same directory as Transaction.java, UTXO.java,
 * UTXOPool.java, Crypto.java,
 * TxHandler.java and MaxFeeTxHandler.java (if present).
 * - Compile: javac *.java
 * - Run: java TestHarness
 */
public class TestHarness {

    // Utility: sign tx input 'index' with private key and add signature to tx
    private static void signInput(Transaction tx, int index, PrivateKey priv) throws Exception {
        byte[] msg = tx.getRawDataToSign(index);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(priv);
        sig.update(msg);
        byte[] signature = sig.sign();
        tx.addSignature(signature, index);
    }

    // Utility: hex short for a tx hash
    private static String shortHex(byte[] h) {
        if (h == null)
            return "null";
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(6, h.length);
        for (int i = 0; i < limit; i++) {
            sb.append(String.format("%02x", h[i]));
        }
        return sb.toString();
    }

    // Print UTXOPool contents
    private static void printPool(UTXOPool pool) {
        ArrayList<UTXO> list = pool.getAllUTXO();
        System.out.println("UTXOPool (" + list.size() + " entries):");
        for (UTXO u : list) {
            Transaction.Output out = pool.getTxOutput(u);
            System.out.printf("  UTXO(tx=%s, idx=%d) value=%.4f\n", shortHex(u.getTxHash()), u.getIndex(), out.value);
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("=== TestHarness start ===");

        // 1) generate two RSA keypairs (A and B)
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kpA = kpg.generateKeyPair();
        KeyPair kpB = kpg.generateKeyPair();

        // 2) Create a genesis transaction that pays 10.0 to A
        Transaction genesis = new Transaction();
        genesis.addOutput(10.0, kpA.getPublic());
        genesis.finalize(); // important so getHash() is non-null
        System.out.println("Genesis tx hash: " + shortHex(genesis.getHash()));

        // 3) Put genesis output into initial UTXOPool
        UTXOPool initialPool = new UTXOPool();
        UTXO ut0 = new UTXO(genesis.getHash(), 0);
        initialPool.addUTXO(ut0, genesis.getOutput(0));
        System.out.println("Initial pool created.");
        printPool(initialPool);

        // 4) Build a valid transaction Tx1: A spends genesis -> 5 to B, 4.5 back to A
        // (fee 0.5)
        Transaction tx1 = new Transaction();
        tx1.addInput(genesis.getHash(), 0);
        tx1.addOutput(5.0, kpB.getPublic());
        tx1.addOutput(4.5, kpA.getPublic());
        // sign input 0 with A's private key
        signInput(tx1, 0, kpA.getPrivate());
        tx1.finalize();

        System.out.println("\nBuilt tx1 (spends genesis): hash=" + shortHex(tx1.getHash()));

        // 5) Run TxHandler on this single tx
        TxHandler handler = new TxHandler(initialPool);
        Transaction[] accepted1 = handler.handleTxs(new Transaction[] { tx1 });
        System.out.println("TxHandler accepted count (should be 1): " + accepted1.length);
        printPool(handler.getUTXOPool() != null ? handler.getUTXOPool() : initialPool);
        // Note: If utxoPool is private, print using reflection or just re-inspect by
        // running another check:
        // We'll create a TxHandler.getUTXOPool() accessor if you want persistent
        // inspection.
        // For now, just create a new handler and check accepted again to show behavior.

        // Since utxoPool field is private, let's reconstruct simple check:
        TxHandler handler2 = new TxHandler(initialPool);
        Transaction[] accepted2 = handler2.handleTxs(new Transaction[] { tx1 });
        System.out.println("Accepted2 count: " + accepted2.length + " (after applying to new handler)");
        // We can inspect pool by making a small probe tx that tries to spend tx1's
        // output to ensure tx1's outputs became UTXOs.
        // But simpler: print that tx1 was accepted and tx1.getHash() exists:
        System.out.println("tx1 hash: " + shortHex(tx1.getHash()));

        // 6) Double-spend test: txDouble1 and txDouble2 both try to spend the same
        // genesis output
        Transaction txDouble1 = new Transaction();
        txDouble1.addInput(genesis.getHash(), 0);
        txDouble1.addOutput(6.0, kpB.getPublic());
        signInput(txDouble1, 0, kpA.getPrivate());
        txDouble1.finalize();

        Transaction txDouble2 = new Transaction();
        txDouble2.addInput(genesis.getHash(), 0);
        txDouble2.addOutput(9.0, kpB.getPublic()); // different value
        signInput(txDouble2, 0, kpA.getPrivate());
        txDouble2.finalize();

        TxHandler handlerDouble = new TxHandler(initialPool);
        Transaction[] acceptedDouble = handlerDouble.handleTxs(new Transaction[] { txDouble1, txDouble2 });
        System.out.println("\nDouble-spend scenario: proposals=2, accepted=" + acceptedDouble.length +
                " (should be 1). Accepted hashes:");
        for (Transaction t : acceptedDouble) {
            System.out.println("  " + shortHex(t.getHash()));
        }

        // 7) Parent -> Child in same epoch: parent creates output spent by child
        // Parent: spends genesis -> output to A (3.0) and to A (rest)
        Transaction parent = new Transaction();
        parent.addInput(genesis.getHash(), 0);
        parent.addOutput(6.0, kpA.getPublic()); // output 0
        parent.addOutput(3.0, kpA.getPublic()); // output 1
        signInput(parent, 0, kpA.getPrivate());
        parent.finalize();

        // Child: spends parent's output 0 -> give 5.0 to B
        Transaction child = new Transaction();
        child.addInput(parent.getHash(), 0);
        child.addOutput(5.0, kpB.getPublic());
        // sign child's input with A's private key (the owner of parent output)
        signInput(child, 0, kpA.getPrivate());
        child.finalize();

        TxHandler handlerPC = new TxHandler(initialPool);
        Transaction[] acceptedPC = handlerPC.handleTxs(new Transaction[] { parent, child });
        System.out.println("\nParent-child in same epoch: accepted count (should be 2) = " + acceptedPC.length);
        for (Transaction t : acceptedPC) {
            System.out.println("  accepted: " + shortHex(t.getHash()));
        }

        // 8) MaxFeeTxHandler test: create two conflicting txs with different fees
        // txHighFee spends genesis -> outputs sum 8.0 (fee 2.0)
        Transaction txHighFee = new Transaction();
        txHighFee.addInput(genesis.getHash(), 0);
        txHighFee.addOutput(8.0, kpB.getPublic()); // fee = 2.0
        signInput(txHighFee, 0, kpA.getPrivate());
        txHighFee.finalize();

        // txLowFee spends genesis -> outputs sum 9.6 (fee 0.4)
        Transaction txLowFee = new Transaction();
        txLowFee.addInput(genesis.getHash(), 0);
        txLowFee.addOutput(9.6, kpB.getPublic()); // fee = 0.4
        signInput(txLowFee, 0, kpA.getPrivate());
        txLowFee.finalize();

        MaxFeeTxHandler maxHandler = new MaxFeeTxHandler(initialPool);
        Transaction[] chosen = maxHandler.handleTxs(new Transaction[] { txHighFee, txLowFee });
        System.out.println("\nMaxFee selection: chosen count (should be 1) = " + chosen.length);
        if (chosen.length > 0) {
            System.out.println("  chosen tx hash: " + shortHex(chosen[0].getHash()));
        }

        System.out.println("\n=== TestHarness end ===");
    }
}
