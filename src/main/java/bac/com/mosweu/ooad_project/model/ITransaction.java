package bac.com.mosweu.ooad_project.model;

/** Defines the money-moving operations supported by transactional account types. */
public interface ITransaction {
    /** Adds a positive amount to the account. */
    void deposit(double amount);

    /** Applies the account type's withdrawal rules to a requested amount. */
    void withdraw(double amount);
}
