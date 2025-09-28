import java.util.ArrayList;

/**
 * MaxFeeTxHandler: returns a subset of transactions (from proposals) that is valid and
 * maximizes total fees (sum of inputs - sum of outputs).
 *
 * Strategy: recursive backtracking.
 */
public class MaxFeeTxHandler {

    private UTXOPool utxoPool;

    public MaxFeeTxHandler(UTXOPool utxoPool) {
        this.utxoPool = new UTXOPool(utxoPool);
    }

    /**
     * Public API: returns an array of transactions (subset of possibleTxs) that is valid
     * and maximizes total fees.
     */
    public Transaction[] handleTxs(Transaction[] possibleTxs) {
        if (possibleTxs == null || possibleTxs.length == 0) return new Transaction[0];

        // Keep track of best solution found
        ArrayList<Transaction> bestSolution = new ArrayList<Transaction>();
        double[] bestFee = new double[] { Double.NEGATIVE_INFINITY };

        // Start backtracking with an initial copy of the pool
        UTXOPool startPool = new UTXOPool(this.utxoPool);

        // Convert possibleTxs to ArrayList for convenience
        ArrayList<Transaction> candidates = new ArrayList<Transaction>();
        for (Transaction tx : possibleTxs) candidates.add(tx);

        // Start recursive search
        backtrack(candidates, 0, startPool, new ArrayList<Transaction>(), 0.0, bestSolution, bestFee);

        // Convert bestSolution to array and return
        Transaction[] result = new Transaction[bestSolution.size()];
        result = bestSolution.toArray(result);
        return result;
    }

    /**
     * Recursive backtracking:
     * - idx: current index in candidates
     * - pool: current UTXOPool reflecting accepted transactions so far
     * - currentList: accepted transactions so far
     * - currentFee: total fee so far
     * - bestSolution / bestFee: output references for best currently-known solution
     */
    private void backtrack(ArrayList<Transaction> candidates, int idx, UTXOPool pool,
                           ArrayList<Transaction> currentList, double currentFee,
                           ArrayList<Transaction> bestSolution, double[] bestFee) {
        // If at end, compare and update best
        if (idx >= candidates.size()) {
            if (currentFee > bestFee[0]) {
                bestFee[0] = currentFee;
                bestSolution.clear();
                bestSolution.addAll(currentList);
            }
            return;
        }

        Transaction tx = candidates.get(idx);

        // Option 1: try to include tx if valid against current pool
        if (isValidTxAgainstPool(tx, pool)) {
            // compute fee for this tx relative to 'pool'
            double fee = computeTxFee(tx, pool); // inputs - outputs (uses pool)
            // create new pool copy and apply tx changes
            UTXOPool newPool = new UTXOPool(pool);
            // remove consumed UTXOs
            for (int i = 0; i < tx.numInputs(); i++) {
                Transaction.Input in = tx.getInput(i);
                UTXO consumed = new UTXO(in.prevTxHash, in.outputIndex);
                newPool.removeUTXO(consumed);
            }
            // add new UTXOs for outputs
            byte[] txHash = tx.getHash();
            for (int k = 0; k < tx.numOutputs(); k++) {
                UTXO created = new UTXO(txHash, k);
                newPool.addUTXO(created, tx.getOutput(k));
            }

            // include and recurse
            currentList.add(tx);
            backtrack(candidates, idx + 1, newPool, currentList, currentFee + fee, bestSolution, bestFee);
            // backtrack remove
            currentList.remove(currentList.size() - 1);
        }

        // Option 2: skip this tx
        backtrack(candidates, idx + 1, pool, currentList, currentFee, bestSolution, bestFee);
    }

    /**
     * Validate tx against provided pool using same rules as assignment.
     */
    private boolean isValidTxAgainstPool(Transaction tx, UTXOPool pool) {
        if (tx == null) return false;

        double sumInputs = 0.0;
        double sumOutputs = 0.0;
        java.util.Set<UTXO> seen = new java.util.HashSet<UTXO>();

        int nInputs = tx.numInputs();
        for (int i = 0; i < nInputs; i++) {
            Transaction.Input in = tx.getInput(i);
            if (in == null) return false;
            if (in.prevTxHash == null) return false;

            UTXO utxo = new UTXO(in.prevTxHash, in.outputIndex);
            if (!pool.contains(utxo)) return false;

            Transaction.Output prevOut = pool.getTxOutput(utxo);
            if (prevOut == null) return false;

            if (!Crypto.verifySignature(prevOut.address, tx.getRawDataToSign(i), in.signature)) return false;

            if (seen.contains(utxo)) return false;
            seen.add(utxo);

            sumInputs += prevOut.value;
        }

        for (int j = 0; j < tx.numOutputs(); j++) {
            Transaction.Output out = tx.getOutput(j);
            if (out == null) return false;
            if (out.value < 0) return false;
            sumOutputs += out.value;
        }

        if (sumInputs < sumOutputs) return false;
        return true;
    }

    /**
     * Compute fee for a transaction relative to the given pool:
     * fee = sum(inputs values from pool) - sum(outputs)
     *
     * Assumes inputs referenced are present in the pool (caller should check).
     */
    private double computeTxFee(Transaction tx, UTXOPool pool) {
        double sumInputs = 0.0;
        for (int i = 0; i < tx.numInputs(); i++) {
            Transaction.Input in = tx.getInput(i);
            UTXO utxo = new UTXO(in.prevTxHash, in.outputIndex);
            Transaction.Output prevOut = pool.getTxOutput(utxo);
            if (prevOut == null) {
                // invalid; caller should not call computeTxFee in that case
                return Double.NEGATIVE_INFINITY;
            }
            sumInputs += prevOut.value;
        }
        double sumOutputs = 0.0;
        for (int j = 0; j < tx.numOutputs(); j++) {
            sumOutputs += tx.getOutput(j).value;
        }
        return sumInputs - sumOutputs;
    }
}