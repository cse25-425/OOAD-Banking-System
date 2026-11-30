package bac.com.mosweu.ooad_project.service;

import bac.com.mosweu.ooad_project.dao.AccountDAO;
import bac.com.mosweu.ooad_project.dao.AccountDAO.AccountRecord;
import bac.com.mosweu.ooad_project.model.Account;
import bac.com.mosweu.ooad_project.model.ChequeAccount;
import bac.com.mosweu.ooad_project.model.ITransaction;
import bac.com.mosweu.ooad_project.model.InvestmentAccount;
import bac.com.mosweu.ooad_project.model.SavingsAccount;
import java.math.BigDecimal;
import java.sql.SQLException;

/** Coordinates account business rules in the domain model with persistent DAO operations. */
public class AccountService {
    private final AccountDAO accountDAO;

    /** Creates the service using the application's standard account DAO. */
    public AccountService() {
        this(new AccountDAO());
    }

    /** Allows tests or callers to supply a specific account DAO implementation. */
    AccountService(AccountDAO accountDAO) {
        this.accountDAO = accountDAO;
    }

    /** Validates a new account with its domain type before persisting it. */
    public void openAccount(
            String accountNumber,
            String customerId,
            String accountType,
            String branch,
            String employerName,
            String employerAddress,
            BigDecimal openingBalance)
            throws SQLException {
        if (openingBalance == null) {
            throw new IllegalArgumentException("Opening balance is required.");
        }

        Account account = createModel(
                accountNumber, accountType, branch, employerName, employerAddress, openingBalance.doubleValue(), true);
        accountDAO.createAccount(
                account.getAccountNumber(),
                customerId,
                accountType,
                account.getBranch(),
                employerName,
                employerAddress,
                openingBalance);
    }

    /** Applies domain transaction rules, then atomically persists the balance and history. */
    public void transact(String accountNumber, String customerId, BigDecimal amount, boolean withdrawal)
            throws SQLException {
        if (amount == null) {
            throw new IllegalArgumentException("Amount is required.");
        }

        AccountRecord record = accountDAO.getAccount(accountNumber, customerId);
        if (record == null) {
            throw new IllegalArgumentException("Account was not found or does not belong to this customer.");
        }
        Account account = createModel(
                record.accountNumber(),
                record.accountType(),
                record.branch(),
                record.employerName(),
                record.employerAddress(),
                record.balance().doubleValue(),
                false);
        restoreStatus(account, record.status());

        ITransaction transaction = account;
        if (withdrawal) {
            transaction.withdraw(amount.doubleValue());
            accountDAO.withdraw(accountNumber, customerId, amount);
        } else {
            transaction.deposit(amount.doubleValue());
            accountDAO.deposit(accountNumber, customerId, amount);
        }
    }

    /** Converts persisted account data and type information into the matching domain model. */
    private static Account createModel(
            String accountNumber,
            String accountType,
            String branch,
            String employerName,
            String employerAddress,
            double balance,
            boolean opening) {
        return switch (accountType) {
            case "Savings" -> new SavingsAccount(accountNumber, branch, balance);
            case "Investment" ->
                opening
                        ? new InvestmentAccount(accountNumber, branch, balance)
                        : InvestmentAccount.restore(accountNumber, branch, balance);
            case "Cheque" ->
                opening
                        ? new ChequeAccount(accountNumber, branch, balance, employerName, employerAddress)
                        : ChequeAccount.restore(accountNumber, branch, balance, employerName, employerAddress);
            default -> throw new IllegalArgumentException("Unsupported account type.");
        };
    }

    /** Recreates a persisted lifecycle state on the in-memory account model. */
    private static void restoreStatus(Account account, String status) {
        switch (status) {
            case "ACTIVE" -> account.activate();
            case "SUSPENDED" -> {
                account.activate();
                account.suspend();
            }
            case "CLOSED" -> {
                account.activate();
                account.close();
            }
            case "NEW" -> {
                // New accounts are not normally persisted, so retain the model's initial state.
            }
            default -> throw new IllegalStateException("Unknown account status: " + status);
        }
    }
}
