package bac.com.mosweu.ooad_project.view;

import bac.com.mosweu.ooad_project.Launcher;
import bac.com.mosweu.ooad_project.dao.CustomerDAO;
import java.io.IOException;
import java.sql.SQLException;
import java.util.UUID;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

/** Collects new-customer details and delegates registration to the customer DAO. */
public class RegistrationController {
    @FXML
    private TextField firstNameField;

    @FXML
    private TextField surnameField;

    @FXML
    private TextField addressField;

    @FXML
    private TextField usernameField;

    @FXML
    private PasswordField passwordField;

    @FXML
    private PasswordField confirmPasswordField;

    /** Validates the form, creates a customer, and opens the login screen. */
    @FXML
    private void handleRegister() {
        String firstName = value(firstNameField);
        String surname = value(surnameField);
        String address = value(addressField);
        String username = value(usernameField);
        String password = passwordField.getText();
        String confirmation = confirmPasswordField.getText();

        if (firstName.isBlank() || surname.isBlank() || address.isBlank() || username.isBlank() || password.isBlank()) {
            show(Alert.AlertType.WARNING, "Missing Information", "Complete all fields before registering.");
            return;
        }
        if (!password.equals(confirmation)) {
            show(Alert.AlertType.WARNING, "Password Mismatch", "The passwords do not match.");
            return;
        }

        try {
            new CustomerDAO()
                    .createCustomer(UUID.randomUUID().toString(), firstName, surname, address, username, password);
            show(Alert.AlertType.INFORMATION, "Registration Complete", "Your customer profile has been created.");
            showLogin();
        } catch (SQLException e) {
            show(Alert.AlertType.ERROR, "Registration Failed", e.getMessage());
        } catch (IOException e) {
            show(Alert.AlertType.ERROR, "Navigation Error", e.getMessage());
        }
    }

    /** Returns from registration to the login screen. */
    @FXML
    private void handleBackToLogin() {
        try {
            showLogin();
        } catch (IOException e) {
            show(Alert.AlertType.ERROR, "Navigation Error", e.getMessage());
        }
    }

    /** Loads and displays the login scene. */
    private void showLogin() throws IOException {
        FXMLLoader loader = new FXMLLoader(Launcher.class.getResource("login-view.fxml"));
        Stage stage = (Stage) usernameField.getScene().getWindow();
        stage.setScene(new Scene(loader.load(), 400, 300));
    }

    /** Reads a text field and trims it, returning an empty string for a null value. */
    private static String value(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    /** Creates and displays a modal JavaFX alert for registration feedback. */
    private void show(Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message == null ? "An unexpected error occurred." : message);
        alert.showAndWait();
    }
}
