package org.jimm.android;

import android.content.Context;

import org.jimm.legacy.transport.ProxyTunnel;

import java.io.EOFException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

final class UiErrors {
    private static final Pattern RANGE = Pattern.compile("(Server port|Proxy port|Authorization timeout|BOS timeout) must be between 1 and ([0-9]+)");

    private static final Pattern ROSTER_ERROR = Pattern.compile("Roster update rejected: .* [(]code=(0x[0-9A-Fa-f]+)[)]");

    private UiErrors() { }

    static String describe(Context context, Throwable error) {
        if (error == null) return context.getString(R.string.connect_generic_error);
        if (!isRussian(context)) return describe(context, error.getMessage());
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ProxyTunnel.ProxyException proxy) return context.getString(switch (proxy.failure) {
                case DNS -> R.string.test_proxy_dns;
                case CONNECTION -> R.string.test_proxy_connection;
                case AUTHENTICATION -> R.string.test_proxy_authentication;
                case CERTIFICATE -> R.string.test_proxy_certificate;
                case DESTINATION_DENIED -> R.string.test_proxy_denied;
                case DESTINATION_UNREACHABLE -> R.string.test_proxy_unreachable;
                case PROTOCOL -> R.string.test_proxy_protocol;
            });
            if (cause instanceof UnknownHostException) return context.getString(R.string.test_proxy_dns);
            if (cause instanceof EOFException) return context.getString(R.string.connect_server_eof);
            if (cause instanceof ConnectException) return context.getString(R.string.connect_network_error);
            if (cause instanceof SocketTimeoutException && resource(error.getMessage()) == 0) {
                return context.getString(R.string.request_timeout);
            }
            if (cause.getCause() == cause) break;
        }
        return describe(context, error.getMessage());
    }

    static String describe(Context context, String detail) {
        if (detail == null || detail.trim().isEmpty()) return context.getString(R.string.connect_generic_error);
        int resource = resource(detail);
        if (resource != 0 && (isRussian(context) || detail.startsWith("Group ") || detail.startsWith("Invalid "))) {
            return context.getString(resource);
        }
        if (detail.startsWith("Group creation rejected (") && detail.endsWith(")")) {
            return context.getString(R.string.group_creation_rejected,
                    detail.substring("Group creation rejected (".length(), detail.length() - 1));
        }
        var rosterError = ROSTER_ERROR.matcher(detail);
        if (rosterError.matches() && "0x000E".equalsIgnoreCase(rosterError.group(1))) {
            return context.getString(R.string.roster_authorization_required);
        }
        if (!isRussian(context)) return detail;
        if (detail.startsWith("Server closed the connection")) return context.getString(R.string.connect_server_eof);
        if (detail.startsWith("Saved to ")) return context.getString(R.string.chat_export_saved, detail.substring(9));
        if (detail.startsWith("Received: ")) return context.getString(R.string.transfer_saved, detail.substring(10));
        if (rosterError.matches()) return context.getString(R.string.roster_error_code, rosterError.group(1));
        var range = RANGE.matcher(detail);
        if (range.matches()) {
            int field = switch (range.group(1)) {
                case "Proxy port" -> R.string.proxy_port_label;
                case "Authorization timeout" -> R.string.ui_authorization_timeout_sec;
                case "BOS timeout" -> R.string.ui_bos_session_timeout_sec;
                default -> R.string.ui_port;
            };
            return context.getString(R.string.connect_number_range, context.getString(field), range.group(2));
        }
        return context.getString(R.string.connect_generic_error);
    }

    static String describeProgress(Context context, String step) {
        int resource = resource(step);
        return resource == 0 ? step : context.getString(resource);
    }

    private static boolean isRussian(Context context) {
        return "ru".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    private static int resource(String detail) {
        if (detail == null) return 0;
        return switch (detail) {
            case "The contact is offline or does not support QIP protected messages" -> R.string.chat_protected_unavailable;
            case "Group creation is already in progress" -> R.string.group_creation_busy;
            case "Group creation was not confirmed" -> R.string.group_create_unconfirmed;
            case "Group chat is unavailable" -> R.string.group_unavailable;
            case "Group renaming requires owner or administrator rights" -> R.string.group_rename_admin_only;
            case "Group names can only be changed in group management" -> R.string.group_rename_in_management;
            case "Group creation is not supported by this server" -> R.string.group_creation_unsupported;
            case "Invalid UIN", "Invalid contact UIN" -> R.string.valid_uin;
            case "Active account changed during login" -> R.string.account_changed;
            case "The selected account has changed" -> R.string.account_changed;
            case "Active account has changed" -> R.string.account_changed;
            case "Authorization timed out" -> R.string.connect_state_authorization;
            case "Opening the BOS session timed out" -> R.string.connect_state_bos;
            case "Connection attempt was superseded" -> R.string.connect_cancelled;
            case "Enter the account password" -> R.string.connect_missing_password;
            case "Opening the authorization connection" -> R.string.connect_opening_authorization;
            case "Opening the BOS session" -> R.string.connect_opening_bos;
            case "BOS session opened" -> R.string.connect_bos_opened;
            case "Opening socket..." -> R.string.connect_opening_socket;
            case "Loading..." -> R.string.ui_loading;
            case "Requesting MD5 auth key..." -> R.string.connect_request_md5;
            case "Sending MD5 credentials..." -> R.string.connect_send_md5;
            case "Authorization completed" -> R.string.connect_online;
            case "Could not save proxy settings" -> R.string.proxy_save_failed;
            case "Server did not return the full profile" -> R.string.profile_partial;
            case "File rejected", "File declined" -> R.string.transfer_rejected;
            case "Attachment cache is full" -> R.string.attachment_cache_full;
            case "File offer expired" -> R.string.transfer_expired;
            case "File received" -> R.string.transfer_received;
            case "File transfer rejected" -> R.string.transfer_rejected;
            case "Enter a valid UIN" -> R.string.valid_uin;
            case "Enter a valid email address" -> R.string.profile_valid_email;
            case "File sent" -> R.string.transfer_sent;
            case "File transfer cancelled" -> R.string.transfer_cancelled;
            case "File transfer timed out" -> R.string.transfer_timed_out;
            case "Not enough storage space" -> R.string.transfer_storage_full;
            case "File resumption failed. Ask the sender to send the file again." -> R.string.oft_resume_failed;
            case "Recipient did not confirm the resume position" -> R.string.oft_resume_unconfirmed;
            case "This file is already being received" -> R.string.oft_already_receiving;
            case "File transfer interrupted" -> R.string.transfer_interrupted;
            case "Reconnect failed" -> R.string.connect_retry_failed;
            case "Connection lost. Reconnect and try again." -> R.string.connect_lost;
            case "Main session is not connected" -> R.string.connect_not_connected;
            case "No account credentials" -> R.string.connect_no_credentials;
            case "Network changed or was lost" -> R.string.connect_network_changed;
            case "Authorization failed" -> R.string.connect_authorization_failed;
            case "Network error" -> R.string.connect_network_error;
            case "Set a server in Accounts or Network settings" -> R.string.connect_server_required;
            case "Sending client hello..." -> R.string.connect_client_hello;
            case "Waiting for server hello..." -> R.string.connect_server_hello;
            case "Sending credentials..." -> R.string.connect_sending_credentials;
            case "Waiting for auth cookie..." -> R.string.connect_waiting_cookie;
            case "The active account changed" -> R.string.account_changed;
            case "Select an account first" -> R.string.account_select_first;
            case "Secure credential storage is unavailable" -> R.string.account_secure_unavailable;
            case "Saved credentials are unavailable. Enter the password again." -> R.string.account_enter_password_again;
            case "Could not save the account" -> R.string.account_save_failed;
            case "Could not remove the account" -> R.string.account_remove_failed;
            case "Could not update account" -> R.string.account_update_failed;
            case "Could not save credentials" -> R.string.account_credentials_save_failed;
            case "Session closed before the server replied" -> R.string.session_closed_reply;
            case "Offline · saved details" -> R.string.profile_cached_offline;
            case "Could not load user details" -> R.string.profile_load_failed;
            case "Unable to open selected file" -> R.string.transfer_open_source_failed;
            case "File is too large" -> R.string.transfer_too_large;
            case "Unable to create download" -> R.string.transfer_download_create_failed;
            case "Unable to create Downloads/Jimm" -> R.string.transfer_download_directory_failed;
            case "Unable to open download folder" -> R.string.file_folder_uri_lost;
            case "Unable to open download" -> R.string.transfer_download_open_failed;
            case "Unable to publish download" -> R.string.transfer_download_publish_failed;
            case "Unable to remove incomplete download" -> R.string.transfer_download_remove_failed;
            case "File checksum differs from the offer", "Recipient reported a different OFT2 checksum" -> R.string.transfer_bad_checksum;
            case "File header differs from the accepted offer" -> R.string.transfer_bad_header;
            case "Recipient did not confirm the whole file" -> R.string.transfer_not_confirmed;
            case "Direct file transfer requires a local IPv4 address" -> R.string.transfer_needs_ipv4;
            case "The connection changed" -> R.string.connect_network_changed;
            default -> 0;
        };
    }
}
