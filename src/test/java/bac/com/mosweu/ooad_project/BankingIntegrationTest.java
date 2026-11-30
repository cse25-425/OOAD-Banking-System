package bac.com.mosweu.ooad_project;

import bac.com.mosweu.ooad_project.dao.AccountDAO;
import bac.com.mosweu.ooad_project.dao.CustomerDAO;
import bac.com.mosweu.ooad_project.database.DatabaseInitializer;
import bac.com.mosweu.ooad_project.model.AccountStatus;
import bac.com.mosweu.ooad_project.model.ChequeAccount;
import bac.com.mosweu.ooad_project.model.ITransaction;
import bac.com.mosweu.ooad_project.model.SavingsAccount;
import bac.com.mosweu.ooad_project.security.PasswordHasher;
import bac.com.mosweu.ooad_project.service.AccountService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.YearMonth;

/** Executable integration smoke test for persistence, account rules, and authentication. */
public final class BankingIntegrationTest {
    /** Prevents instantiation because this class is run only through its main entry point. */
    private BankingIntegrationTest() {}

    /** Runs the integration smoke checks against a temporary H2 database and prints the result. */
    public static void main(String[] args) throws Exception {
        Path temporaryDirectory = Files.createTempDirectory("banking-integration-");
        Path databaseBase = temporaryDirectory.resolve("bankdb");
        System.setProperty("bank.db.path", databaseBase.toString());

        try {
            createLegacySchema(databaseBase);
            runChecks();
            System.out.println("Banking integration checks passed.");
        } finally {
            try (Connection conn = DriverManager.getConnection(
                            DatabaseInitializer.URL, DatabaseInitializer.USER, DatabaseInitializer.PASSWORD);
                    var statement = conn.createStatement()) {
                statement.execute("SHUTDOWN");
            }
            try (var files = Files.list(temporaryDirectory)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(temporaryDirectory);
            System.clearProperty("bank.db.path");
        }
    }

    /** Executes authentication, persistence, interest, transaction, and lifecycle checks. */
    private static void runChecks() throws Exception {
        DatabaseInitializer.initialize();
        CustomerDAO customers = new CustomerDAO();
        customers.migrateLegacyPasswords();
        check(
                "T002".equals(customers.authenticate("legacy-user", "legacy-secret")),
                "legacy schema and password migrate without changing credentials");
        customers.createCustomer("T001", "Test", "Customer", "Test address", "test-user", "secret");
        check("T001".equals(customers.authenticate("test-user", "secret")), "registered login succeeds");

        customers.createCustomer("T003", "Locked", "Customer", "Test address", "locked-user", "lock-secret");
        customers.authenticate("locked-user", "wrong");
        customers.authenticate("locked-user", "wrong");
        customers.authenticate("locked-user", "wrong");
        check(customers.authenticate("locked-user", "lock-secret") == null, "three failures lock login");

        try (Connection conn = DriverManager.getConnection(
                        DatabaseInitializer.URL, DatabaseInitializer.USER, DatabaseInitializer.PASSWORD);
                PreparedStatement query =
                        conn.prepareStatement("SELECT password FROM Customer WHERE customerId = 'T001'");
                ResultSet rs = query.executeQuery()) {
            check(rs.next() && PasswordHasher.isHashed(rs.getString(1)), "password is stored as a hash");
        }

        AccountDAO accounts = new AccountDAO();
        AccountService accountService = new AccountService();
        accountService.transact("LC01", "T002", new BigDecimal("25.00"), false);
        checkBalance(accounts, "T002", "Cheque", "125.00");
        accountService.openAccount("S001", "T001", "Savings", "Main", null, null, new BigDecimal("2000.00"));
        accountService.openAccount("I001", "T001", "Investment", "Main", null, null, new BigDecimal("3000.00"));
        accountService.openAccount(
                "C001", "T001", "Cheque", "Main", "Example Employer", "Employer address", BigDecimal.ZERO);

        YearMonth testMonth = YearMonth.of(2026, 11);
        accounts.applyMonthlyInterestToAllAccounts(testMonth);
        accounts.applyMonthlyInterestToAllAccounts(testMonth);
        checkBalance(accounts, "T002", "Savings", "1000.50");
        check(accounts.getTransactionHistory("T002").size() == 3, "legacy transaction history is preserved");
        checkBalance(accounts, "T001", "Savings", "2001.00");
        checkBalance(accounts, "T001", "Investment", "3150.00");

        accountService.transact("I001", "T001", new BigDecimal("50.00"), false);
        accountService.transact("I001", "T001", new BigDecimal("25.00"), true);
        checkBalance(accounts, "T001", "Investment", "3175.00");
        accounts.updateAccountStatus("C001", "T001", "SUSPEND");
        boolean suspendedAccountRejected = false;
        try {
            accountService.transact("C001", "T001", BigDecimal.ONE, false);
        } catch (IllegalStateException expected) {
            suspendedAccountRejected = true;
        }
        check(suspendedAccountRejected, "suspended account rejects transactions");
        accounts.updateAccountStatus("C001", "T001", "REACTIVATE");
        accountService.transact("C001", "T001", new BigDecimal("10.00"), false);
        accountService.transact("C001", "T001", new BigDecimal("10.00"), true);
        accounts.updateAccountStatus("C001", "T001", "CLOSE");
        check(
                accounts.getAccounts("T001").stream()
                        .anyMatch(account -> account.accountNumber().equals("C001")
                                && account.status().equals(AccountStatus.CLOSED.name())),
                "account status transitions persist");
        check(
                accounts.getTransactionHistory("T001").size() == 8,
                "history includes opening deposits, interest, deposits, and withdrawals");

        ChequeAccount model = new ChequeAccount("MODEL-1", "Main", 100, "Employer", "Address");
        model.activate();
        ITransaction transaction = model;
        transaction.deposit(25);
        transaction.withdraw(10);
        model.suspend();
        model.reactivate();
        transaction.withdraw(115);
        model.close();
        check(model.getStatus() == AccountStatus.CLOSED, "account lifecycle reaches the closed state");

        boolean savingsWithdrawalRejected = false;
        try {
            new SavingsAccount("MODEL-2", "Main", 100).withdraw(1);
        } catch (UnsupportedOperationException expected) {
            savingsWithdrawalRejected = true;
        }
        check(savingsWithdrawalRejected, "savings withdrawal rule is enforced");
    }

    /** Creates an older database layout to verify schema migration and password migration behavior. */
    private static void createLegacySchema(Path databaseBase) throws Exception {
        String url = "jdbc:h2:file:" + databaseBase.toAbsolutePath().toString().replace('\\', '/');
        try (Connection conn = DriverManager.getConnection(url, "sa", "");
                var statement = conn.createStatement()) {
            statement.execute("""
                CREATE TABLE Customer (
                    customerId VARCHAR(50) PRIMARY KEY,
                    firstName VARCHAR(50),
                    surname VARCHAR(50),
                    username VARCHAR(50) UNIQUE,
                    password VARCHAR(50)
                )
                """);
            statement.execute("""
                INSERT INTO Customer (customerId, firstName, surname, username, password)
                VALUES ('T002', 'Legacy', 'Customer', 'legacy-user', 'legacy-secret')
                """);
            statement.execute("""
                CREATE TABLE Account (
                    accountNumber VARCHAR(50) PRIMARY KEY,
                    customerId VARCHAR(50),
                    accountType VARCHAR(50),
                    balance DOUBLE,
                    FOREIGN KEY (customerId) REFERENCES Customer(customerId)
                )
                """);
            statement.execute("INSERT INTO Account VALUES ('LS01', 'T002', 'Savings', 1000.00)");
            statement.execute("INSERT INTO Account VALUES ('LC01', 'T002', 'Cheque', 100.00)");
            statement.execute("""
                CREATE TABLE BankTransaction (
                    transactionId BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    accountNumber VARCHAR(50),
                    transactionType VARCHAR(20) CHECK (transactionType IN ('DEPOSIT', 'WITHDRAWAL')),
                    amount DECIMAL(19, 2) CHECK (amount > 0),
                    createdAt TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    FOREIGN KEY (accountNumber) REFERENCES Account(accountNumber)
                )
                """);
            statement.execute("""
                INSERT INTO BankTransaction (accountNumber, transactionType, amount)
                VALUES ('LS01', 'DEPOSIT', 1000.00)
                """);
        }
    }

    /** Reads a persisted account-type balance and verifies it equals the expected value. */
    private static void checkBalance(AccountDAO dao, String customerId, String accountType, String expected)
            throws Exception {
        check(
                dao.getBalance(customerId, accountType).compareTo(new BigDecimal(expected)) == 0,
                accountType + " balance matches");
    }

    /** Throws a descriptive assertion failure when an integration condition is false. */
    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError("Integration check failed: " + description);
        }
    }
}
