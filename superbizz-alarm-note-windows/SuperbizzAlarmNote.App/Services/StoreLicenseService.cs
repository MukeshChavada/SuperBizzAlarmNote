using System.Windows;
using System.Windows.Interop;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;
using Windows.Services.Store;
using WinRT.Interop;

namespace SuperbizzAlarmNote.App.Services;

public sealed record StoreCheckResult(bool IsProActive, string DisplayPrice, string Message);

/// <summary>
/// Wraps Microsoft Store StoreContext for $2/year Pro add-on licensing without serial keys.
/// Gracefully handles unpackaged local execution outside Microsoft Store MSIX.
/// </summary>
public sealed class StoreLicenseService
{
    private readonly AppDatabase _db;

    public StoreLicenseService(AppDatabase db)
    {
        _db = db;
    }

    private static bool IsRunningAsPackagedMsix()
    {
        try
        {
            _ = global::Windows.ApplicationModel.Package.Current;
            return true;
        }
        catch
        {
            return false;
        }
    }

    public async Task<StoreCheckResult> RefreshLicenseAsync(Window ownerWindow)
    {
        if (!IsRunningAsPackagedMsix())
        {
            bool cached = _db.GetSettings().IsProSubscribed;
            return new StoreCheckResult(
                IsProActive: cached,
                DisplayPrice: TrialPolicy.ProDisplayPrice,
                Message: "Running unpackaged build. Microsoft Store licensing activates automatically when packaged via MSIX."
            );
        }

        try
        {
            var context = StoreContext.GetDefault();
            var hwnd = new WindowInteropHelper(ownerWindow).Handle;
            if (hwnd != IntPtr.Zero)
            {
                InitializeWithWindow.Initialize(context, hwnd);
            }

            var license = await context.GetAppLicenseAsync();
            bool hasAddon = license.AddOnLicenses.Values.Any(addon =>
                addon.IsActive &&
                addon.InAppOfferToken.Contains(TrialPolicy.StoreProAddonId, StringComparison.OrdinalIgnoreCase));

            _db.SetSetting("is_pro_subscribed", hasAddon ? "true" : "false");

            string price = TrialPolicy.ProDisplayPrice;
            var products = await context.GetAssociatedStoreProductsAsync(new[] { "Durable", "UnmanagedConsumable" });
            var matching = products.Products.Values.FirstOrDefault(p =>
                p.InAppOfferToken.Equals(TrialPolicy.StoreProAddonId, StringComparison.OrdinalIgnoreCase));
            if (matching is not null && !string.IsNullOrWhiteSpace(matching.Price.FormattedPrice))
            {
                price = $"{matching.Price.FormattedPrice} / year";
            }

            return new StoreCheckResult(
                IsProActive: hasAddon,
                DisplayPrice: price,
                Message: hasAddon
                    ? "Superbizz Pro license verified via Microsoft Store."
                    : "No active Store add-on found for this Microsoft account."
            );
        }
        catch (Exception ex)
        {
            bool cached = _db.GetSettings().IsProSubscribed;
            return new StoreCheckResult(
                IsProActive: cached,
                DisplayPrice: TrialPolicy.ProDisplayPrice,
                Message: $"Microsoft Store check deferred offline ({ex.Message})."
            );
        }
    }

    public async Task<StoreCheckResult> PurchaseProAsync(Window ownerWindow)
    {
        if (!IsRunningAsPackagedMsix())
        {
            return new StoreCheckResult(
                IsProActive: _db.GetSettings().IsProSubscribed,
                DisplayPrice: TrialPolicy.ProDisplayPrice,
                Message: "Package as MSIX and link to Microsoft Partner Center to complete live Store purchases."
            );
        }

        try
        {
            var context = StoreContext.GetDefault();
            var hwnd = new WindowInteropHelper(ownerWindow).Handle;
            if (hwnd != IntPtr.Zero)
            {
                InitializeWithWindow.Initialize(context, hwnd);
            }

            var products = await context.GetAssociatedStoreProductsAsync(new[] { "Durable" });
            var addon = products.Products.Values.FirstOrDefault(p =>
                p.InAppOfferToken.Equals(TrialPolicy.StoreProAddonId, StringComparison.OrdinalIgnoreCase));

            if (addon is null)
            {
                return new StoreCheckResult(
                    IsProActive: false,
                    DisplayPrice: TrialPolicy.ProDisplayPrice,
                    Message: $"Store add-on '{TrialPolicy.StoreProAddonId}' is not published in Partner Center yet."
                );
            }

            var result = await context.RequestPurchaseAsync(addon.StoreId);
            return result.Status switch
            {
                StorePurchaseStatus.Succeeded or StorePurchaseStatus.AlreadyPurchased =>
                    await ConfirmPurchasedAsync(),
                StorePurchaseStatus.NotPurchased =>
                    new StoreCheckResult(false, TrialPolicy.ProDisplayPrice, "Purchase cancelled."),
                _ =>
                    new StoreCheckResult(false, TrialPolicy.ProDisplayPrice, $"Store status: {result.Status}")
            };
        }
        catch (Exception ex)
        {
            return new StoreCheckResult(
                IsProActive: false,
                DisplayPrice: TrialPolicy.ProDisplayPrice,
                Message: $"Store purchase error: {ex.Message}"
            );
        }

        async Task<StoreCheckResult> ConfirmPurchasedAsync()
        {
            await Task.CompletedTask;
            _db.SetSetting("is_pro_subscribed", "true");
            return new StoreCheckResult(true, TrialPolicy.ProDisplayPrice, "Superbizz Pro unlocked via Microsoft Store!");
        }
    }
}
