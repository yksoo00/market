import type { Metadata } from "next";
import { RequireLogin } from "@/components/auth/RequireLogin";
import { MobileTabBar } from "@/components/common/MobileTabBar";
import { ProfileEditor } from "@/components/my/ProfileEditor";
import { my } from "@/messages/my";

export const metadata: Metadata = { title: my.profile.title };

export default function MyProfilePage() {
  return (
    <>
      <main className="flex-1 min-h-0 overflow-y-auto px-4 @md:px-6 py-4 @md:py-6">
        <div className="w-full max-w-[560px] mx-auto flex flex-col gap-4">
          <h1 className="px-1 text-xl font-bold">{my.profile.title}</h1>
          <div className="@container bg-surface border border-line rounded-md p-5 @md:p-6">
            <RequireLogin>
              <ProfileEditor />
            </RequireLogin>
          </div>
        </div>
      </main>
      <MobileTabBar active="" />
    </>
  );
}
