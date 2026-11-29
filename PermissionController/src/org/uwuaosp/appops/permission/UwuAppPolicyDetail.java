/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.uwuaosp.appops.permission;

import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.permissioncontroller.R;
import com.android.permissioncontroller.permission.ui.handheld.PermissionFooterPreference;
import com.android.permissioncontroller.permission.ui.handheld.PermissionPreferenceCategory;
import com.android.permissioncontroller.permission.ui.handheld.SettingsWithLargeHeader;
import com.android.permissioncontroller.permission.ui.handheld.v36.AppPermissionFooterLinkPreference;
import com.android.permissioncontroller.permission.ui.handheld.v36.AppPermissionFragment;
import com.android.permissioncontroller.permission.ui.handheld.v36.PermissionSelectorWithWidgetPreference;
import com.android.permissioncontroller.permission.utils.Utils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Adapts uwu policies to the native permission detail screen and its widgets. */
public final class UwuAppPolicyDetail implements DefaultLifecycleObserver {
    private static final Uri URI = Uri.parse("content://org.uwuaosp.appops");
    private final AppPermissionFragment mFragment;
    private final Context mUserContext;
    private final String mPackageName;
    private final String mFeature;
    private final UserHandle mUser;
    private final Map<String, PermissionSelectorWithWidgetPreference[]> mChoices =
            new LinkedHashMap<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final ContentObserver mObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            refresh();
        }
    };
    private PermissionFooterPreference mFooter;
    private boolean mActive;
    private boolean mSaving;
    private int mGeneration;

    public static boolean supports(String group) {
        return "uwu_control_clipboard".equals(group) || "uwu_control_sensor".equals(group);
    }

    public static Intent createIntent(Context context, String packageName,
            String feature, UserHandle user) {
        return new Intent(Intent.ACTION_MANAGE_APP_PERMISSION)
                .setPackage(context.getPackageName())
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(Intent.EXTRA_PERMISSION_GROUP_NAME, "uwu_control_" + feature)
                .putExtra(Intent.EXTRA_USER, user);
    }

    public UwuAppPolicyDetail(AppPermissionFragment fragment, String packageName,
            String group, UserHandle user) {
        mFragment = fragment;
        mPackageName = packageName;
        mFeature = "uwu_control_clipboard".equals(group) ? "clipboard" : "sensor";
        mUser = user;
        mUserContext = Utils.getUserContext(fragment.requireContext(), user);
        fragment.getLifecycle().addObserver(this);
    }

    /** Reuses the footer links inflated from the system app_permission XML. */
    public void bind(CharSequence appLabel) {
        Context context = mFragment.getPreferenceManager().getContext();
        PreferenceScreen screen = mFragment.getPreferenceScreen();
        AppPermissionFooterLinkPreference appLink =
                mFragment.findPreference("app_permission_footer_link_1");
        AppPermissionFooterLinkPreference appsLink =
                mFragment.findPreference("app_permission_footer_link_2");
        mFooter = mFragment.findPreference("app_permission_footer");
        for (int i = screen.getPreferenceCount() - 1; i >= 0; i--) {
            Preference preference = screen.getPreference(i);
            if (!(preference instanceof SettingsWithLargeHeader.LargeHeaderPreference)) {
                screen.removePreference(preference);
            }
        }
        mChoices.clear();
        if ("clipboard".equals(mFeature)) {
            addChoices(screen, "read", R.string.uwu_control_clipboard_read);
            addChoices(screen, "write", R.string.uwu_control_clipboard_write);
        } else {
            addChoices(screen, "sensor", R.string.uwu_control_sensor);
        }
        appLink.setSummary(context.getString(
                R.string.app_permission_footer_app_permissions_link, appLabel));
        appLink.setOnPreferenceClickListener(preference -> {
            open(Intent.ACTION_MANAGE_APP_PERMISSIONS);
            return true;
        });
        appsLink.setOnPreferenceClickListener(preference -> {
            open(Intent.ACTION_MANAGE_PERMISSION_APPS);
            return true;
        });
        appLink.setOrder(100);
        appsLink.setOrder(101);
        mFooter.setOrder(102);
        screen.addPreference(appLink);
        screen.addPreference(appsLink);
        screen.addPreference(mFooter);
        mFooter.setVisible(false);
        mFragment.requireActivity().setTitle(context.getString(R.string.app_permission_title,
                context.getString("clipboard".equals(mFeature)
                        ? R.string.uwu_control_clipboard : R.string.uwu_control_sensor)));
    }

    private void addChoices(PreferenceScreen screen, String operation, int title) {
        Context context = mFragment.getPreferenceManager().getContext();
        PermissionPreferenceCategory category = new PermissionPreferenceCategory(context);
        category.setKey("uwu_policy_" + operation);
        category.setOrder(10 + mChoices.size());
        category.setTitle(context.getString(R.string.app_permission_header,
                context.getString(title)));
        screen.addPreference(category);
        int[] labels = "sensor".equals(operation)
                ? new int[] {R.string.app_permission_button_allow,
                        R.string.uwu_control_sensor_block_on_launch,
                        R.string.uwu_control_sensor_block_always}
                : new int[] {R.string.app_permission_button_allow,
                        R.string.app_permission_button_ask, R.string.app_permission_button_deny};
        PermissionSelectorWithWidgetPreference[] choices =
                new PermissionSelectorWithWidgetPreference[labels.length];
        for (int i = 0; i < labels.length; i++) {
            int policy = i;
            PermissionSelectorWithWidgetPreference choice =
                    new PermissionSelectorWithWidgetPreference(context);
            choice.setKey("uwu_policy_" + operation + "_" + i);
            choice.setTitle(labels[i]);
            choice.setPersistent(false);
            choice.setEnabled(false);
            choice.setOnClickListener(preference -> save(operation, policy));
            category.addPreference(choice);
            choices[i] = choice;
        }
        mChoices.put(operation, choices);
    }

    private void open(String action) {
        Intent intent = new Intent(action).setPackage(mFragment.requireContext().getPackageName())
                .putExtra(Intent.EXTRA_USER, mUser);
        if (Intent.ACTION_MANAGE_APP_PERMISSIONS.equals(action)) {
            intent.putExtra(Intent.EXTRA_PACKAGE_NAME, mPackageName);
        } else {
            intent.putExtra(Intent.EXTRA_PERMISSION_GROUP_NAME, "uwu_control_" + mFeature);
        }
        mFragment.requireActivity().startActivityAsUser(intent, mUser);
    }

    @Override
    public void onResume(@NonNull LifecycleOwner owner) {
        mActive = true;
        mUserContext.getContentResolver().registerContentObserver(URI, true, mObserver);
        refresh();
    }

    @Override
    public void onPause(@NonNull LifecycleOwner owner) {
        mActive = false;
        mGeneration++;
        mUserContext.getContentResolver().unregisterContentObserver(mObserver);
    }

    @Override
    public void onDestroy(@NonNull LifecycleOwner owner) {
        mExecutor.shutdown();
        mHandler.removeCallbacksAndMessages(null);
    }

    private void setEnabled(boolean enabled) {
        for (PermissionSelectorWithWidgetPreference[] choices : mChoices.values()) {
            for (Preference choice : choices) choice.setEnabled(enabled);
        }
    }

    private void save(String operation, int policy) {
        if (!mActive || mSaving) return;
        mSaving = true;
        mGeneration++;
        setEnabled(false);
        mExecutor.execute(() -> {
            boolean saved = false;
            try {
                Bundle input = new Bundle();
                input.putString("operation", operation);
                input.putInt("policy", policy);
                Bundle result = mUserContext.getContentResolver().call(
                        URI, "set_app_policy", mPackageName, input);
                saved = result != null && result.getBoolean("saved");
            } catch (RuntimeException ignored) {
                // Re-read the actual policy rather than showing an optimistic selection.
            }
            boolean success = saved;
            mHandler.post(() -> {
                mSaving = false;
                if (!mActive || !mFragment.isAdded()) return;
                if (!success) Toast.makeText(mFragment.requireContext(),
                        R.string.uwu_control_save_failed, Toast.LENGTH_SHORT).show();
                refresh();
            });
        });
    }

    private void refresh() {
        if (!mActive || mSaving) return;
        int generation = ++mGeneration;
        mExecutor.execute(() -> {
            Bundle result = null;
            try {
                result = mUserContext.getContentResolver().call(
                        URI, "get_app_policy_detail", mPackageName, null);
            } catch (RuntimeException ignored) {
                // A failed read must not look like an allowed policy.
            }
            Bundle detail = result;
            mHandler.post(() -> {
                if (!mActive || generation != mGeneration || !mFragment.isAdded()) return;
                if (detail == null) {
                    setEnabled(false);
                    mFooter.setSummary(R.string.uwu_control_unavailable);
                    mFooter.setVisible(true);
                    return;
                }
                boolean editable = !"clipboard".equals(mFeature)
                        || detail.getBoolean("editable", false);
                for (Map.Entry<String, PermissionSelectorWithWidgetPreference[]> entry
                        : mChoices.entrySet()) {
                    int selected = detail.getInt(entry.getKey(), -1);
                    PermissionSelectorWithWidgetPreference[] choices = entry.getValue();
                    for (int i = 0; i < choices.length; i++) {
                        choices[i].setChecked(selected == i);
                        choices[i].setEnabled(editable);
                    }
                }
                boolean promptsOff = "clipboard".equals(mFeature)
                        && !detail.getBoolean("prompts_enabled", false);
                mFooter.setVisible(!editable || promptsOff);
                mFooter.setSummary(!editable ? R.string.uwu_control_system_managed
                        : R.string.uwu_control_clipboard_prompts_off);
            });
        });
    }
}
