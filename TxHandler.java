import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/**
 * TxHandler: implements transaction validation and an algorithm to return a maximal set
 * of mutually valid transactions from a set of proposed transactions.
 */
public class TxHandler {

    private UTXOPool utxoPool;

    /**
     * Creates a public ledger whose current UTXOPool is a defensive copy of {@code utxoPool}.
     */
    public TxHandler(UTXOPool utxoPool) {
        // Defensive copy
        this.utxoPool = new UTXOPool(utxoPool);
    }

    /**
     * Returns true if the transaction {@code tx} is valid under the current utxoPool using the
     * five checks described in the assignment. This uses the handler's internal UTXOPool.
     */
    public boolean isValidTx(Transaction tx) {
        return isValidTxAgainstPool(tx, this.utxoPool);
    }

    /**
     * Helper: validate a transaction against a provided UTXOPool (does not mutate the pool).
     */
    private boolean isValidTxAgainstPool(Transaction tx, UTXOPool pool) {
        if (tx == null) return false;

        double sumInputs = 0.0;
        double sumOutputs = 0.0;

        Set<UTXO> seenUTXOs = new HashSet<UTXO>();

        int nInputs = tx.numInputs();
        // (1), (2), (3), accumulate inputs
        for (int i = 0; i < nInputs; i++) {
            Transaction.Input in = tx.getInput(i);
            if (in == null) return false;

            byte[] prevHash = in.prevTxHash;
            int outputIndex = in.outputIndex;

            // Null prevTxHash is invalid for these transactions (no coinbase support)
            if (prevHash == null) return false;

            UTXO utxo = new UTXO(prevHash, outputIndex);

            // (1) claimed output must be in pool
            if (!pool.contains(utxo)) {
                return false;
            }

            // (2) signature must be valid
            Transaction.Output prevOut = pool.getTxOutput(utxo);
            if (prevOut == null) return false; // defensive

            java.security.PublicKey pubKey = prevOut.address;
            byte[] message = tx.getRawDataToSign(i);
            byte[] signature = in.signature;
            if (message == null || signature == null) return false;

            if (!Crypto.verifySignature(pubKey, message, signature)) {
                return false;
            }

            // (3) no double claiming within tx
            if (seenUTXOs.contains(utxo)) {
                return false;
            }
            seenUTXOs.add(utxo);

            sumInputs += prevOut.value;
        }

        // (4) outputs non-negative and sum them
        int nOutputs = tx.numOutputs();
        for (int j = 0; j < nOutputs; j++) {
            Transaction.Output out = tx.getOutput(j);
            if (out == null) return false;
            if (out.value < 0) return false;
            sumOutputs += out.value;
        }

        // (5) input sum >= output sum
        if (sumInputs < sumOutputs) {
            return false;
        }

        return true;
    }
public UTXOPool getUTXOPool() {
    return utxoPool;
}
    /**
     * Handles an epoch: from an unordered array of proposed transactions, returns a
     * *maximal* (not necessarily maximum) set of mutually valid transactions and updates
     * the handler's UTXOPool accordingly.
     *
     * Approach: iterative greedy scanning. Keep accepting any transaction valid against the
     * current working pool, update the working pool, repeat until no more transactions can be
     * accepted in a full pass.
     */
    public Transaction[] handleTxs(Transaction[] possibleTxs) {
        if (possibleTxs == null) return new Transaction[0];

        ArrayList<Transaction> accepted = new ArrayList<Transaction>();
        boolean[] used = new boolean[possibleTxs.length];

        // working copy so we can accept txs and make their outputs available to other txs
        UTXOPool workingPool = new UTXOPool(this.utxoPool);

        boolean progress = true;
        while (progress) {
            progress = false;
            for (int t = 0; t < possibleTxs.length; t++) {
                if (used[t]) continue;
                Transaction tx = possibleTxs[t];
                if (isValidTxAgainstPool(tx, workingPool)) {
                    // Accept this transaction
                    used[t] = true;
                    accepted.add(tx);
                    progress = true;

                    // Remove consumed UTXOs
                    for (int i = 0; i < tx.numInputs(); i++) {
                        Transaction.Input in = tx.getInput(i);
                        UTXO consumed = new UTXO(in.prevTxHash, in.outputIndex);
                        workingPool.removeUTXO(consumed);
                    }

                    // Add new UTXOs created by this tx (use tx.getHash())
                    byte[] txHash = tx.getHash();
                    for (int k = 0; k < tx.numOutputs(); k++) {
                        UTXO created = new UTXO(txHash, k);
                        workingPool.addUTXO(created, tx.getOutput(k));
                    }
                }
            }
        }

        // Persist the updated pool
        this.utxoPool = workingPool;

        // Return accepted transactions
        Transaction[] result = new Transaction[accepted.size()];
        result = accepted.toArray(result);
        return result;
    }
}